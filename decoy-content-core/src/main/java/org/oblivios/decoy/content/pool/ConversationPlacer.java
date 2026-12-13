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
import java.util.EnumSet;
import java.util.TreeSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.DayKind;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.style.StyleBook;
import org.oblivios.decoy.content.style.StyleVector;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldBuilder;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.world.WorldPlace;

/**
 * Places the personal conversations of the pool in the chronicle by their annotations (plan Task 26). Only a
 * conversation of format 2 that passes {@link AnnotationGate} is placed. Its start day satisfies the day notes, leaves
 * the persona free for every event it plans, and shares no day with an earlier conversation of its thread; its clock
 * times stay as written.
 *
 * <p>Placed are conversations that presume only facts the persona has, with every slot but {@code CLUB} filled from the
 * world and the notes, events that name sides or roles, the rewrite (kept only when it holds every fact of the pool
 * text) and the judge, each place trying at most four candidates. Group conversations are placed after the threads, as
 * many as the pack's range, members from the relations the kind allows; the reserve for the roll-forward is the
 * conversations that no date can contradict (ruling 163). Presence notes are not read yet.
 */
public final class ConversationPlacer {
    private static final Pattern SLOT = Pattern.compile("\\{([A-Z_]+)\\}");
    /** The markers that become the picture of an MMS, and {@code [link]}, which has no source and is never placed. */
    private static final Pattern MEDIA_MARKER = Pattern.compile("\\[(?:photo|video|sticker|link|voice[^\\]]*)]", Pattern.CASE_INSENSITIVE);
    private static final Pattern PICTURE_MARKER = Pattern.compile("\\s*\\[(?:photo|video|sticker|voice[^\\]]*)]\\s*", Pattern.CASE_INSENSITIVE);
    /** A message text as the phone holds it: the picture markers are gone, the rest is as written. */
    static String stored(String text) {
        return MEDIA_MARKER.matcher(text).find() ? PICTURE_MARKER.matcher(text).replaceAll(" ").trim() : text;
    }

    /** The slots the placer fills; {@code CLUB} is not among them, since no club data exists. */
    private static final Set<String> FILLED = Set.of("NAME_A", "NAME_B", "NAME_C", "NAME_D", "NAME_E", "NAME_F", "NAME_G", "NAME_H",
            "NAME_OTHER", "PLACE_CAFE", "PLACE_SHOP", "SUPERMARKET", "CITY", "DAY", "TIME", "AMOUNT");
    /** The conversations the roll-forward may keep for itself: one per contact of a close relation, at most this many [assumption]. */
    private static final int RESERVE = 8;
    /** Two messages of a thread are at least this far apart where the written minute allows it: nobody types and sends faster [assumption]. */
    static final long MIN_GAP_MILLIS = 2_000;
    private static final Set<PersonaProfile.FriendGroup> HOBBY = EnumSet.of(PersonaProfile.FriendGroup.MUSIC,
            PersonaProfile.FriendGroup.SPORT, PersonaProfile.FriendGroup.GAMING);
    private static final Set<Relation> FRIENDS = EnumSet.of(Relation.FRIEND, Relation.BEST_FRIEND, Relation.OLD_FRIEND);
    /** The first candidate and at most three replacements per place, the rewrite and the judge being the cost [assumption]. */
    private static final int TRIES = 4;
    /** An event without an end note lasts this long [assumption]. */
    private static final long DEFAULT_EVENT_MINUTES = 60;
    /**
     * The kinds the persona's routine makes itself. A conversation that says the persona is at work, at school or on a
     * child's run is placed inside the routine's own block of that kind, which is busy by definition: asking the
     * persona to be free for it put such a conversation only on the days without that block (T-DAY-KIND, ADR-384). The
     * block is the event, so the conversation adds none; a note of these kinds that leaves traces cannot be bound to
     * a block and its conversation is not placed.
     */
    /** What a payment of a conversation can be for; the kinds that S-CAUSE takes as the cause of a payment text. */
    private static final Set<EventKind> PURCHASE_KINDS = EnumSet.of(EventKind.BOOKING, EventKind.ORDER, EventKind.SHOP_VISIT);
    private static final Set<EventKind> ROUTINE_KINDS = EnumSet.of(EventKind.WORK, EventKind.SCHOOL, EventKind.BRING_CHILD,
            EventKind.FETCH_CHILD);

    private ConversationPlacer() {}

    /** How many conversations a contact of this relation is owed, before chance; the figures are [assumption]. */
    public static int weight(Relation r) {
        return switch (r) {
            case PARTNER -> 8;
            case BEST_FRIEND -> 5;
            case DATE -> 3;
            case FRIEND, PARENT, SIBLING, CHILD, HOUSEMATE -> 2;
            case ACQUAINTANCE -> 0;
            default -> 1;
        };
    }

    /** Places without rewriting or judging: every conversation is marked unrewritten, so no device takes the plan. */
    public static Placed place(World w, Chronicle frame, StyleBook styles, LanguagePack lang, CountryPack pack, List<PoolConversation> pool,
            Draws d) {
        return place(w, frame, styles, lang, pack, pool, d, null, null);
    }

    /** {@code rewriter} and {@code judge} are the local model on the device; either is null where none is given. */
    public static Placed place(World w, Chronicle frame, StyleBook styles, LanguagePack lang, CountryPack pack, List<PoolConversation> pool,
            Draws d, Rewriter rewriter, Judge judge) {
        return place(w, frame, styles, lang, pack, pool, d, Leanings.NONE, rewriter, judge);
    }

    /** As above, following what the persona's setup answers add to the world: {@link Leanings}. */
    public static Placed place(World w, Chronicle frame, StyleBook styles, LanguagePack lang, CountryPack pack, List<PoolConversation> pool,
            Draws d, Leanings leanings, Rewriter rewriter, Judge judge) {
        return new Run(w, frame, styles, lang, pack, d, leanings, rewriter, judge).place(pool);
    }

    /** A conversation filled and dated, with the events it brings, before the rewrite and the judge have taken it. */
    private record Pending(PoolConversation source, FilledConversation filled, List<Event> events) {}

    /** The end of an event that starts at {@code from}; {@code until} is the end note, null where there is none. */
    static Instant eventEnd(LocalTime until, Instant from, ZoneId zone) {
        if (until == null) {
            return from.plusSeconds(DEFAULT_EVENT_MINUTES * 60);
        }
        LocalDate day = LocalDate.ofInstant(from, zone);
        // an end earlier on the clock than the start is on the next day, as a block of the routine
        Instant to = (until.isBefore(LocalTime.ofInstant(from, zone)) ? day.plusDays(1) : day).atTime(until).atZone(zone).toInstant();
        return to.isAfter(from) ? to : from.plusSeconds(DEFAULT_EVENT_MINUTES * 60);
    }

    /** The first word of a given name. */
    static String given(WorldPerson p) {
        return p.given().trim().split("\\s+")[0];
    }

    /** What the persona calls the person: the form of address of the world, else the given name. */
    static String calledBy(WorldPerson p) {
        return p.addressedAs() == null || p.addressedAs().isBlank() ? given(p) : p.addressedAs().trim();
    }

    /** Whether the person holds the role to the persona. */
    public static boolean holds(Role role, WorldPerson p) {
        Relation r = p.relation();
        return switch (role) {
            case OWN_CHILD -> r == Relation.CHILD;
            case PARTNER -> r == Relation.PARTNER;
            case MUTUAL_FRIEND -> r == Relation.FRIEND || r == Relation.BEST_FRIEND || r == Relation.OLD_FRIEND;
            case OTHER_RELATIVE -> r == Relation.STEP_PARENT || r == Relation.GRANDPARENT || r == Relation.IN_LAW || r == Relation.RELATIVE;
            case COLLEAGUE -> r == Relation.COLLEAGUE || r == Relation.MANAGER || r == Relation.REPORT;
            case PARENT -> r == Relation.PARENT;
            case SIBLING -> r == Relation.SIBLING;
            case PET -> false;
        };
    }

    /** Whether a person of the world may be a member of a group of the kind. */
    static boolean allowed(GroupKind kind, WorldPerson p) {
        Relation r = p.relation();
        return switch (kind) {
            case HOUSEHOLD -> r == Relation.PARTNER || r == Relation.CHILD || r == Relation.HOUSEMATE;
            case FAMILY -> r.isFamily();
            case SIBLINGS -> r == Relation.SIBLING;
            case FRIENDS -> r == Relation.FRIEND || r == Relation.BEST_FRIEND;
            case OLD_FRIENDS -> FRIENDS.contains(r);
            case HOUSE_SHARE -> r == Relation.HOUSEMATE;
            case WORK_TEAM -> r == Relation.COLLEAGUE || r == Relation.MANAGER;
            case SHIFT_ROSTER -> r == Relation.COLLEAGUE;
            case STUDY_PROJECT, CLASS -> r == Relation.CLASSMATE;
            case SCHOOL_PARENTS -> r == Relation.PARENT_OF_FRIEND;
            case SPORT_TEAM -> r == Relation.TEAMMATE;
            case HOBBY_CLUB, GAMING -> FRIENDS.contains(r) && HOBBY.contains(p.group());
            case NEIGHBOURHOOD -> r == Relation.NEIGHBOUR;
            case TRIP, EVENT, MOVING, FUNERAL -> FRIENDS.contains(r) || r.isFamily();
        };
    }

    /** What a conversation names besides its two sides, resolved for one contact. */
    private record Cast(Map<Role, WorldPerson> holders, String other, String cafe, String shop, String supermarket, String city) {}

    private static final class Run {
        final World world;
        final Chronicle frame;
        final StyleBook styles;
        final LanguagePack lang;
        final CountryPack pack;
        final Rewriter rewriter;
        final Judge judge;
        final Draws draws;
        final ZoneId zone;
        final LocalDate today;
        final Set<LocalDate> workDays;
        final Set<LocalDate> schoolDays;
        final Set<LocalDate> holidays;
        final Set<LocalDate> publicHolidays;
        final Leanings leanings;
        /** Built once: {@code Chronicle.availability()} sorts every event of the chronicle at each call. */
        final Availability availability;
        final Set<String> used = new HashSet<>();
        final List<Event> events = new ArrayList<>();

        Run(World world, Chronicle frame, StyleBook styles, LanguagePack lang, CountryPack pack, Draws draws, Leanings leanings,
                Rewriter rewriter, Judge judge) {
            this.leanings = leanings;
            this.rewriter = rewriter;
            this.judge = judge;
            this.world = world;
            this.frame = frame;
            this.styles = styles;
            this.lang = lang;
            this.pack = pack;
            this.draws = draws;
            this.zone = frame.zone();
            this.availability = frame.availability();
            this.today = LocalDate.ofInstant(frame.now(), zone);
            this.workDays = days(EventKind.WORK);
            this.schoolDays = days(EventKind.SCHOOL, EventKind.BRING_CHILD, EventKind.FETCH_CHILD);
            this.holidays = days(EventKind.PUBLIC_HOLIDAY, EventKind.SCHOOL_HOLIDAY);
            this.publicHolidays = days(EventKind.PUBLIC_HOLIDAY);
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
            Map<String, Integer> ineligible = new HashMap<>();
            List<PoolConversation> eligible = new ArrayList<>();
            for (PoolConversation c : pool) {
                String why = ineligible(c);
                if (why == null) {
                    eligible.add(c);
                } else {
                    ineligible.merge(why, 1, Integer::sum);
                }
            }
            List<Demand> demand = new ArrayList<>();
            Map<Relation, List<PoolConversation>> byRelation = new EnumMap<>(Relation.class);
            List<PoolConversation> groupPool = new ArrayList<>();
            for (PoolConversation c : eligible) {
                if (c.isGroup()) {
                    groupPool.add(c);
                } else {
                    byRelation.computeIfAbsent(c.sides().get(1).relation(), k -> new ArrayList<>()).add(c);
                }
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
                int wanted = Math.max(1, (int) Math.round(weight * leanings.volume() * (0.5 + r.nextDouble())));
                List<PoolConversation> ofRelation = byRelation.getOrDefault(contact.relation(), List.of());
                List<PoolConversation> fitting = ordered(ofRelation.stream().filter(c -> fits(c, self, contact)).toList(), r);
                List<FilledConversation> thread = new ArrayList<>();
                Iterator<PoolConversation> candidates = fitting.iterator();
                int unplaceable = 0;
                int refused = 0;
                for (int place = 0; place < wanted; place++) {
                    // the first candidate that the rewrite and the judge take, or one of at most three replacements
                    for (int asked = 0; asked < TRIES && candidates.hasNext(); ) {
                        PoolConversation c = candidates.next();
                        if (used.contains(c.id())) {
                            continue;
                        }
                        Pending pending = prepare(c, List.of(contact), thread);
                        if (pending == null) {
                            unplaceable++;
                            continue;
                        }
                        used.add(c.id());
                        asked++;
                        FilledConversation f = accept(pending, List.of(contact));
                        if (f != null) {
                            thread.add(f);
                            events.addAll(pending.events());
                            break;
                        }
                        refused++;
                    }
                }
                placed.addAll(thread);
                if (thread.size() < wanted) {
                    unfilled.add(contact.id() + " " + contact.relation() + ": " + thread.size() + " of " + wanted + " places filled");
                    StyleVector towards = styles.personaTowards().get(contact.id());
                    StyleVector theirs = styles.contacts().get(contact.id());
                    if (towards != null && theirs != null) {
                        demand.add(new Demand(contact.id(), contact.relation(), age(self), self.gender(), towards.register(), age(contact),
                                contact.gender(), theirs.register(), dayKinds(), wanted, wanted - thread.size(), ofRelation.size(),
                                fitting.size(), unplaceable, refused));
                    }
                }
            }
            placed.addAll(groups(groupPool, contacts, unfilled));
            return new Placed(placed, reserve(byRelation, contacts), events, unfilled,
                    new Supply(pool.size(), eligible.size(), ineligible, demand));
        }

        /** The kinds of day the chronicle has, which the day notes of a conversation may name. */
        Set<DayKind> dayKinds() {
            Set<DayKind> out = EnumSet.of(DayKind.WEEKEND, DayKind.ANY);
            if (!workDays.isEmpty()) {
                out.add(DayKind.WORKDAY);
            }
            if (!schoolDays.isEmpty()) {
                out.add(DayKind.SCHOOL_DAY);
            }
            if (!holidays.isEmpty()) {
                out.add(DayKind.HOLIDAY);
            }
            return out;
        }

        /**
         * The group conversations: as many as the pack's range, each with members of the relations its kind allows
         * (friend groups from one origin), every side matched like a contact. One set of members is one thread on a
         * phone, so a second conversation of the same members is never placed. A place that four candidates did not fill
         * is lost and reported.
         */
        List<FilledConversation> groups(List<PoolConversation> pool, List<WorldPerson> contacts, List<String> unfilled) {
            RandomGenerator r = draws.stream("groups");
            int[] range = pack.mmsGroups();
            int wanted = range[0] + r.nextInt(range[1] - range[0] + 1);
            WorldPerson self = world.self();
            List<FilledConversation> out = new ArrayList<>();
            Set<Set<String>> casts = new HashSet<>();
            int asked = 0;
            int lost = 0;
            for (PoolConversation c : ordered(pool.stream().filter(x -> fitsPersona(x.sides().get(0), self)).toList(), r)) {
                if (out.size() >= wanted - lost) {
                    break;
                }
                if (used.contains(c.id())) {
                    continue;
                }
                List<WorldPerson> members = assign(c, contacts);
                Set<String> ids = members == null ? Set.of() : members.stream().map(WorldPerson::id).collect(java.util.stream.Collectors.toSet());
                Pending pending = members == null || casts.contains(ids) ? null : prepare(c, members, List.of());
                if (pending == null) {
                    continue;
                }
                used.add(c.id());
                FilledConversation f = accept(pending, members);
                if (f != null) {
                    out.add(f);
                    casts.add(ids);
                    events.addAll(pending.events());
                    asked = 0;
                } else if (++asked >= TRIES) {
                    lost++;
                    asked = 0;
                }
            }
            if (out.size() < wanted) {
                unfilled.add("groups: " + out.size() + " of " + wanted + " places filled");
            }
            return out;
        }

        /** Whether the first side of a conversation is the persona: age, gender and a register of the persona's style. */
        boolean fitsPersona(PoolSide a, WorldPerson self) {
            return a.age().contains(age(self)) && a.gender() == self.gender() && near(a.register(), styles.persona().register());
        }

        /** A person of the circle for every side after the first, of a kind the group allows; null when a side has none. */
        List<WorldPerson> assign(PoolConversation g, List<WorldPerson> contacts) {
            List<WorldPerson> allowed = contacts.stream().filter(p -> allowed(g.group(), p)).toList();
            if (g.group() != GroupKind.FRIENDS && g.group() != GroupKind.OLD_FRIENDS) {
                return assignFrom(g, allowed);
            }
            for (PersonaProfile.FriendGroup origin : new TreeSet<>(allowed.stream().map(WorldPerson::group)
                    .filter(java.util.Objects::nonNull).toList())) {
                List<WorldPerson> got = assignFrom(g, allowed.stream().filter(p -> p.group() == origin).toList());
                if (got != null) {
                    return got;
                }
            }
            return null;
        }

        List<WorldPerson> assignFrom(PoolConversation g, List<WorldPerson> allowed) {
            List<WorldPerson> members = new ArrayList<>();
            Set<String> taken = new HashSet<>();
            for (int i = 1; i < g.sides().size(); i++) {
                PoolSide side = g.sides().get(i);
                WorldPerson found = allowed.stream().filter(p -> !taken.contains(p.id()) && fitsContact(side, p)).findFirst().orElse(null);
                if (found == null) {
                    return null;
                }
                taken.add(found.id());
                members.add(found);
            }
            return members;
        }

        boolean fitsContact(PoolSide side, WorldPerson p) {
            StyleVector theirs = styles.contacts().get(p.id());
            return theirs != null && side.relation() == p.relation() && side.age().contains(age(p)) && side.gender() == p.gender()
                    && near(side.register(), theirs.register());
        }

        /**
         * Up to {@link #RESERVE} one-to-one conversations kept back for the roll-forward, one per contact of a relation
         * that is owed two or more, closest first. The roll-forward moves a conversation to days of its own, so a
         * conversation takes part only when no date can contradict it (ruling 163): no note but a role or an amount.
         * Such a conversation has no event, no start day constraint and no place in a thread.
         */
        List<FilledConversation> reserve(Map<Relation, List<PoolConversation>> byRelation, List<WorldPerson> contacts) {
            WorldPerson self = world.self();
            List<FilledConversation> out = new ArrayList<>();
            for (WorldPerson contact : contacts) {
                if (out.size() >= RESERVE) {
                    break;
                }
                if (weight(contact.relation()) < 2) {
                    continue;
                }
                RandomGenerator r = draws.stream("reserve." + contact.id());
                Iterator<PoolConversation> candidates = ordered(byRelation.getOrDefault(contact.relation(), List.of()).stream()
                        .filter(c -> !used.contains(c.id()) && reservable(c) && fits(c, self, contact)).toList(), r).iterator();
                for (int asked = 0; asked < TRIES && candidates.hasNext(); ) {
                    PoolConversation c = candidates.next();
                    Cast cast = cast(c, List.of(contact));
                    if (cast == null) {
                        continue;
                    }
                    used.add(c.id());
                    asked++;
                    LocalDate first = LocalDate.ofInstant(frame.phoneStart(), zone).plusDays(1);
                    LocalDate last = today.minusDays(1L + lastDay(c));
                    long span = Math.max(1, java.time.temporal.ChronoUnit.DAYS.between(first, last) + 1);
                    LocalDate start = first.plusDays(r.nextInt((int) span));
                    FilledConversation f = accept(new Pending(c, fill(c, List.of(contact), cast, start, List.of()), List.of()), List.of(contact));
                    if (f != null) {
                        out.add(f);
                        break;
                    }
                }
            }
            return out;
        }

        /** Whether no date and no medium can contradict the conversation, once the roll-forward gives it days of its own. */
        static boolean reservable(PoolConversation c) {
            return c.annotations().stream().allMatch(a -> a instanceof RoleNote || a instanceof MoneyNote
                    || a instanceof NeedNote n && n.kind() != NeedNote.Kind.WEEKDAY)
                    && c.messages().stream().noneMatch(m -> MEDIA_MARKER.matcher(m.text()).find());
        }

        /**
         * The first check the conversation fails, or null when it may be placed: {@code format}, {@code language},
         * {@code facts} (it presumes a fact the persona lacks), {@code mix}, {@code shape} (a group where a thread is
         * wanted or the reverse), {@code gate}, {@code voice}, {@code slot} (a slot the placer does not fill, or a name
         * of a side it does not have), {@code note} (an annotation the placer cannot place), {@code needs} (the persona
         * cannot meet what the text takes for granted, ADR-404) and {@code media}.
         */
        String ineligible(PoolConversation c) {
            int sides = c.sides().size();
            if (c.format() != 2) {
                return "format";
            }
            if (!c.language().equals(lang.tag())) {
                return "language";
            }
            if (!leanings.facts().containsAll(c.requires())) {
                return "facts";
            }
            if (!(c.mix().isEmpty() || c.mix().equals(leanings.mixLanguage()))) {
                return "mix";
            }
            if (c.isGroup() == (sides == 2)) {
                return "shape";
            }
            // a persona who sends no voice message has no conversation in which it does
            boolean noVoice = styles.persona().voiceRate() == 0;
            if (!AnnotationGate.findings(c, lang).isEmpty()) {
                return "gate";
            }
            for (PoolMessage m : c.messages()) {
                if (noVoice && m.side() == 'A' && m.text().toLowerCase(java.util.Locale.ROOT).contains("[voice")) {
                    return "voice";
                }
                Matcher x = SLOT.matcher(m.text());
                while (x.find()) {
                    String slot = x.group(1);
                    if (!FILLED.contains(slot) || slot.startsWith("NAME_") && !slot.equals("NAME_OTHER") && slot.charAt(5) - 'A' >= sides) {
                        return "slot"; // a name of a side the conversation does not have
                    }
                }
            }
            Set<Role> others = new HashSet<>();
            for (Annotation a : c.annotations()) {
                if (a instanceof RoleNote n && n.slot() == Slot.NAME_OTHER) {
                    others.add(n.role());
                } else if (a instanceof MoneyNote n && !n.value().matches("\\d{1,6}")) {
                    return "note"; // shortcut: the amount of a pack has whole units only, add decimals with the formats of the pack
                } else if (a instanceof EventNote e && !e.who().stream().allMatch(s -> s.length() == 1 ? s.charAt(0) >= 'A' && s.charAt(0) < 'A' + sides
                        : role(s) != null && role(s) != Role.PET)) {
                    return "note";
                } else if (a instanceof ChangeNote) {
                    return "note"; // shortcut: no lasting change is in the chronicle (ruling 94), so no talk of one is placed; add it with a CHANGE event
                } else if (a instanceof NeedNote n && !met(n, c)) {
                    return "needs";
                }
            }
            for (int n = 1; n <= c.messages().size(); n++) {
                Matcher marker = MEDIA_MARKER.matcher(c.messages().get(n - 1).text());
                while (marker.find()) {
                    if (mediaKey(c, n, marker.group()) == null) {
                        return "media";
                    }
                }
            }
            return others.size() <= 1 ? null : "note";
        }

        /** Whether the persona can meet a need at all; the weekday and the child's age on the day are held with the day. */
        boolean met(NeedNote n, PoolConversation c) {
            Set<PersonaProfile.Fact> facts = leanings.facts();
            return switch (n.kind()) {
                case FACT -> facts.contains(PersonaProfile.Fact.valueOf(n.value()));
                case BOSS -> facts.contains(PersonaProfile.Fact.WORKS) && !facts.contains(PersonaProfile.Fact.SELF_EMPLOYED);
                case CHILD -> childOfAge(Integer.parseInt(n.value()), today);
                case PART -> c.annotations().stream().noneMatch(a -> a instanceof EventNote e && e.id().equals(n.event())
                        && e.at() != null && !inPart(n.value(), e.at().getHour()));
                case WEEKDAY -> true;
                case NEVER -> false;
            };
        }

        /** The hours of a part of the day; they overlap where the words do. {@code [assumption]} */
        boolean inPart(String part, int hour) {
            return switch (part) {
                case "MORNING" -> hour >= 5 && hour < 12;
                case "AFTERNOON" -> hour >= 12 && hour < 18;
                case "EVENING" -> hour >= 17;
                default -> hour >= 22 || hour < 6;
            };
        }

        boolean childOfAge(int least, LocalDate day) {
            return world.people().stream()
                    .anyMatch(p -> p.relation() == Relation.CHILD && Period.between(p.birthDate(), day).getYears() >= least);
        }

        /** The least age the conversation takes a child of the persona to have; 0 when it says none. */
        int leastChildAge(PoolConversation c) {
            return c.annotations().stream().filter(a -> a instanceof NeedNote n && n.kind() == NeedNote.Kind.CHILD)
                    .mapToInt(a -> Integer.parseInt(((NeedNote) a).value())).max().orElse(0);
        }

        /**
         * The key of the picture, video, voice message or sticker that the marker stands for in message {@code n}: the
         * chronicle event that leaves it, or for a sticker the message itself. Null where none can be named, which is
         * every {@code [link]}: no source of addresses is read for a message yet.
         */
        static String mediaKey(PoolConversation c, int n, String marker) {
            String lower = marker.toLowerCase(java.util.Locale.ROOT);
            MediaNote.Kind kind = lower.equals("[photo]") ? MediaNote.Kind.PHOTO : lower.equals("[video]") ? MediaNote.Kind.VIDEO
                    : lower.startsWith("[voice") ? MediaNote.Kind.AUDIO : lower.equals("[sticker]") ? MediaNote.Kind.STICKER : null;
            if (kind == null) {
                return null;
            }
            if (kind == MediaNote.Kind.STICKER) {
                return "sticker:" + c.id() + ":" + n;
            }
            for (Annotation a : c.annotations()) {
                if (a.message() == n && a instanceof MediaNote m && m.kind() == kind) {
                    return eventKey(c, m.event());
                }
            }
            if (kind == MediaNote.Kind.PHOTO) { // the gate also takes an event of the message that leaves a photograph
                for (Annotation a : c.annotations()) {
                    if (a.message() == n && a instanceof EventNote e && e.at() != null && e.leaves().contains(Trace.PHOTO)) {
                        return eventKey(c, e.id());
                    }
                }
            }
            return null;
        }

        /**
         * The chronicle id of the event of the note, null when the note places no event: it has no clock time, or it is a
         * block of the routine, which is the event ({@link #ROUTINE_KINDS}).
         */
        static String eventKey(PoolConversation c, String id) {
            return c.annotations().stream().anyMatch(a -> a instanceof EventNote e && e.id().equals(id) && e.at() != null
                    && !ROUTINE_KINDS.contains(e.kind()))
                    ? "conv:" + c.id() + ":" + id : null;
        }

        static Role role(String name) {
            try {
                return Role.valueOf(name);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        boolean mentions(PoolConversation c, String slot) {
            return c.messages().stream().anyMatch(m -> m.text().contains("{" + slot + "}"));
        }

        /** The people, places and city the conversation names, for this contact; null when the world cannot fill one. */
        Cast cast(PoolConversation c, List<WorldPerson> members) {
            RandomGenerator r = draws.stream("cast." + c.id());
            Set<String> memberIds = new HashSet<>();
            members.forEach(m -> memberIds.add(m.id()));
            Set<Role> roles = new java.util.TreeSet<>();
            String other = "";
            for (Annotation a : c.annotations()) {
                if (a instanceof RoleNote n && n.slot() == Slot.NAME_OTHER && n.role() != Role.PET) {
                    roles.add(n.role());
                } else if (a instanceof EventNote e) {
                    e.who().stream().filter(s -> s.length() > 1).forEach(s -> roles.add(role(s)));
                }
            }
            Map<Role, WorldPerson> holders = new EnumMap<>(Role.class);
            for (Role role : roles) {
                List<WorldPerson> candidates = world.people().stream().filter(p -> !memberIds.contains(p.id()) && holds(role, p)
                        && (role != Role.OWN_CHILD || age(p) >= leastChildAge(c)))
                        .sorted(Comparator.comparing(WorldPerson::id)).toList();
                if (candidates.isEmpty()) {
                    return null;
                }
                holders.put(role, candidates.get(r.nextInt(candidates.size())));
            }
            if (mentions(c, "NAME_OTHER")) {
                Role role = c.annotations().stream().filter(a -> a instanceof RoleNote n && n.slot() == Slot.NAME_OTHER)
                        .map(a -> ((RoleNote) a).role()).findFirst().orElse(null);
                if (role == Role.PET) {
                    List<String> pets = world.pets().stream().map(p -> p.name()).filter(n -> n != null && !n.isBlank()).sorted().toList();
                    if (pets.isEmpty()) {
                        return null;
                    }
                    other = pets.get(r.nextInt(pets.size()));
                } else if (role != null) {
                    other = calledBy(holders.get(role));
                } else {
                    return null;
                }
            }
            String cafe = mentions(c, "PLACE_CAFE") ? venue(PlaceKind.CAFE, r) : "";
            String shop = mentions(c, "PLACE_SHOP") ? venue(PlaceKind.SHOP, r) : "";
            String market = mentions(c, "SUPERMARKET") ? venue(PlaceKind.SUPERMARKET, r) : "";
            String city = mentions(c, "CITY") ? world.place(WorldBuilder.HOME).map(WorldPlace::municipality).orElse("") : "";
            if (cafe == null || shop == null || market == null || mentions(c, "CITY") && city.isBlank()) {
                return null;
            }
            return new Cast(holders, other, cafe, shop, market, city);
        }

        /** The name of one place of the kind, drawn; null when the world has none with a name. */
        String venue(PlaceKind kind, RandomGenerator r) {
            List<String> names = world.places().stream().filter(p -> p.kind() == kind && p.name() != null && !p.name().isBlank())
                    .map(WorldPlace::name).sorted().toList();
            return names.isEmpty() ? null : names.get(r.nextInt(names.size()));
        }

        int age(WorldPerson p) {
            return Period.between(p.birthDate(), today).getYears();
        }

        boolean fits(PoolConversation c, WorldPerson self, WorldPerson contact) {
            PoolSide a = c.sides().get(0);
            PoolSide b = c.sides().get(1);
            StyleVector towards = styles.personaTowards().get(contact.id());
            StyleVector theirs = styles.contacts().get(contact.id());
            return towards != null && theirs != null
                    && a.age().contains(age(self)) && a.gender() == self.gender() && near(a.register(), towards.register())
                    && b.relation() == contact.relation() && b.age().contains(age(contact)) && b.gender() == contact.gender()
                    && near(b.register(), theirs.register());
        }

        static boolean near(StyleVector.Register a, StyleVector.Register b) {
            return Math.abs(a.ordinal() - b.ordinal()) <= 1;
        }

        /** The candidates in a weighted random order: a topic among the persona's interests weighs three times. */
        List<PoolConversation> ordered(List<PoolConversation> candidates, RandomGenerator r) {
            Map<PoolConversation, Double> key = new HashMap<>();
            // the order is ascending: a liked topic draws 1 - (1 - u)^(1/3), the way the picker's descending u^(1/3) weighs it
            // each candidate takes its draw in the order of the ids: the order of the pool file changes nothing
            candidates.stream().sorted(Comparator.comparing(PoolConversation::id)).forEach(c -> {
                double u = r.nextDouble();
                boolean liked = c.topics().stream().anyMatch(t -> leanings.interests().contains(t.toLowerCase(java.util.Locale.ROOT)));
                key.put(c, liked ? 1 - Math.pow(1 - u, 1.0 / 3.0) : u);
            });
            return candidates.stream().sorted(Comparator.comparing((PoolConversation c) -> key.get(c)).thenComparing(PoolConversation::id)).toList();
        }

        static int lastDay(PoolConversation c) {
            return c.messages().stream().mapToInt(PoolMessage::day).max().orElse(0);
        }

        /** The conversation filled and dated for the contact, or null when the world or the chronicle has no place for it. */
        Pending prepare(PoolConversation c, List<WorldPerson> members, List<FilledConversation> thread) {
            Cast cast = cast(c, members);
            if (cast == null) {
                return null;
            }
            List<LocalDate> starts = new ArrayList<>();
            LocalDate last = today.minusDays(1L + lastDay(c));
            for (LocalDate day = LocalDate.ofInstant(frame.phoneStart(), zone).plusDays(1); !day.isAfter(last); day = day.plusDays(1)) {
                WorldPerson child = cast.holders().get(Role.OWN_CHILD);
                if (fitsDay(c, day) && (child == null || Period.between(child.birthDate(), day).getYears() >= leastChildAge(c))
                        && free(c, day) && !overlaps(thread, day, lastDay(c))) {
                    starts.add(day);
                }
            }
            if (starts.isEmpty()) {
                return null;
            }
            LocalDate start = starts.get(draws.stream("start." + c.id()).nextInt(starts.size()));
            List<Event> events = eventsOf(c, members, cast, start);
            FilledConversation filled = fill(c, members, cast, start, events);
            // a minute that is full spills into the next: a burst that ran past now is not on the phone yet, and one that
            // ran into a sleep was not typed by the persona
            boolean past = filled.messages().get(filled.messages().size() - 1).at().isBefore(frame.now());
            boolean awake = filled.messages().stream()
                    .noneMatch(m -> !m.incoming() && availability.asleepWithin(m.at(), Availability.SLEEP_EDGE));
            return past && awake ? new Pending(c, filled, events) : null;
        }

        /**
         * A message that holds a picture, video, voice message or sticker marker becomes an MMS: the marker leaves the body,
         * which may stay empty, and {@code mediaKey} names the event or message the picture belongs to. This runs after
         * the rewrite and the judge, which read the marker. shortcut: one key per message, the first marker's.
         */
        FilledConversation withMedia(PoolConversation c, FilledConversation f) {
            List<SmsMessage> out = new ArrayList<>(f.messages());
            for (int i = 0; i < out.size(); i++) {
                SmsMessage m = out.get(i);
                Matcher marker = MEDIA_MARKER.matcher(m.body());
                if (marker.find()) {
                    String body = stored(m.body());
                    out.set(i, new SmsMessage(m.at(), m.sent(), m.incoming(), body, m.read(), m.from(), m.status(),
                            mediaKey(c, i + 1, marker.group()), m.origin()));
                }
            }
            return f.with(out, f.rewritten());
        }

        /**
         * The rewrite of the pending conversation, kept when it holds every fact of the pool text, and judged; null when
         * either refuses it. Without a rewriter the conversation stays unrewritten, as the picker left it.
         */
        FilledConversation accept(Pending p, List<WorldPerson> members) {
            FilledConversation f = p.filled();
            if (rewriter != null) {
                // the persona writes to a group in its own style, to one person in its style towards that person
                StyleVector owner = members.size() == 1 ? styles.personaTowards().get(members.get(0).id()) : styles.persona();
                f = rewriter.rewrite(f, owner, members.stream().map(m -> styles.contacts().get(m.id())).toList(), lang.tag());
                if (!AnnotationGate.sameFacts(p.source(), f, lang).isEmpty()) {
                    return null;
                }
            }
            return judge == null || judge.judge(f, world.self(), members).ok() ? withMedia(p.source(), f) : null;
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
                } else if (a instanceof NeedNote n) {
                    LocalDate day = start.plusDays(c.messages().get(n.message() - 1).day());
                    if (n.kind() == NeedNote.Kind.WEEKDAY && !day.plusDays(n.dayOffset()).getDayOfWeek().name().startsWith(n.value())
                            || n.kind() == NeedNote.Kind.CHILD && !childOfAge(Integer.parseInt(n.value()), day)) {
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

        /** Whether an event of a conversation placed before takes any part of the time. */
        boolean taken(Instant from, Instant to) {
            return events.stream().anyMatch(o -> from.isBefore(o.end()) && o.start().isBefore(to));
        }

        /**
         * A doctor, a dentist, an office and a tradesperson keep working days [assumption]; a note does not say which of
         * them an appointment is with, so every appointment of a conversation does.
         */
        boolean workingDay(Instant at) {
            LocalDate day = LocalDate.ofInstant(at, zone);
            return !isKind(DayKind.WEEKEND, day) && !publicHolidays.contains(day);
        }

        /**
         * The persona is free for each event of the conversation, of the routine and of the conversations placed before (the
         * events of one conversation may overlap: several notes tell of one occasion), which lies in the past of the
         * chronicle, and writes no message in a sleep (the contact's messages may come at night: the persona's phone shows
         * them, not the persona).
         */
        boolean free(PoolConversation c, LocalDate start) {
            for (PoolMessage m : c.messages()) {
                Instant at = start.plusDays(m.day()).atTime(LocalTime.of(m.minute() / 60, m.minute() % 60)).atZone(zone).toInstant();
                // the message gets a second inside the written minute and a correction may follow up to 15 s later
                if (m.side() == 'A' && (availability.asleepWithin(at, Availability.SLEEP_EDGE)
                        || availability.asleepWithin(at.plusSeconds(75), Availability.SLEEP_EDGE))) {
                    return false;
                }
            }
            for (Annotation a : c.annotations()) {
                if (a instanceof EventNote e && e.at() != null) {
                    Instant from = eventStart(c, e, start);
                    Instant to = eventEnd(e.until(), from, zone);
                    if (to.isAfter(frame.now()) || from.isBefore(frame.phoneStart())
                            || e.kind() == EventKind.APPOINTMENT && !workingDay(from)) {
                        return false;
                    }
                    boolean fits = ROUTINE_KINDS.contains(e.kind())
                            ? e.leaves().isEmpty() && availability.at(from).filter(b -> b.kind() == e.kind()).isPresent()
                            : availability.free(from, to) && !taken(from, to);
                    if (!fits) {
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

        List<Event> eventsOf(PoolConversation c, List<WorldPerson> members, Cast cast, LocalDate start) {
            List<Event> out = new ArrayList<>();
            for (Annotation a : c.annotations()) {
                if (a instanceof EventNote e && e.at() != null && !ROUTINE_KINDS.contains(e.kind())) {
                    Instant from = eventStart(c, e, start);
                    List<String> people = e.who().stream().filter(s -> !s.equals("A"))
                            .map(s -> s.length() == 1 ? members.get(s.charAt(0) - 'B').id() : cast.holders().get(role(s)).id()).toList();
                    out.add(new Event("conv:" + c.id() + ":" + e.id(), e.kind(), from, eventEnd(e.until(), from, zone), zone, "", people,
                            Event.Layer.CONVERSATION, e.leaves(), Map.of(), Origin.world(members.get(0).id())));
                }
            }
            return paidFor(out);
        }

        /**
         * A payment of a conversation is for the last purchase of that conversation that starts at or before it (a share of a
         * booked hotel): the story's rule S-CAUSE asks a payment text for its purchase. A payment before every purchase, or
         * in a conversation with none, keeps the world as its origin.
         * shortcut: a transfer between people with no purchase beside it still has no cause, add a cause for it when one is placed.
         */
        private static List<Event> paidFor(List<Event> events) {
            return events.stream().map(e -> e.kind() != EventKind.PAYMENT ? e : events.stream()
                    .filter(p -> PURCHASE_KINDS.contains(p.kind()) && !p.start().isAfter(e.start()))
                    .max(java.util.Comparator.comparing(Event::start))
                    .map(p -> new Event(e.id(), e.kind(), e.start(), e.end(), e.zone(), e.placeId(), e.people(), e.layer(),
                            e.traces(), e.details(), Origin.event(p.id())))
                    .orElse(e)).toList();
        }

        FilledConversation fill(PoolConversation c, List<WorldPerson> members, Cast cast, LocalDate start, List<Event> events) {
            RandomGenerator delays = draws.stream("sent." + c.id());
            // A phone logs a message to the millisecond: the written minute gets a second of its own, never before the message it follows.
            RandomGenerator inMinute = draws.stream("second." + c.id());
            Instant previous = null;
            WorldPerson self = world.self();
            List<SmsMessage> out = new ArrayList<>();
            for (int i = 0; i < c.messages().size(); i++) {
                PoolMessage m = c.messages().get(i);
                int n = i + 1;
                LocalDate day = start.plusDays(m.day());
                Instant minute = day.atTime(LocalTime.of(m.minute() / 60, m.minute() % 60)).atZone(zone).toInstant();
                long floor = previous != null && previous.plusMillis(MIN_GAP_MILLIS).isAfter(minute)
                        ? previous.toEpochMilli() - minute.toEpochMilli() + MIN_GAP_MILLIS : 0;
                // a written minute the message before has used up to its end holds no more: the message follows it by 2 to 4 seconds,
                // a few seconds into the next minute (a clamp to the last millisecond of the minute was a tell, hostile reading 2026-12-03)
                Instant at = minute.plusMillis(floor >= 60_000 ? floor + inMinute.nextLong(MIN_GAP_MILLIS) : inMinute.nextLong(floor, 60_000));
                previous = at;
                boolean incoming = m.side() != 'A';
                WorldPerson speaker = incoming ? members.get(m.side() - 'B') : null;
                StringBuilder sb = new StringBuilder();
                Matcher x = SLOT.matcher(m.text());
                while (x.find()) {
                    x.appendReplacement(sb, Matcher.quoteReplacement(value(x.group(1), c, n, day, speaker, members, cast)));
                }
                x.appendTail(sb);
                Instant sent = incoming ? at.minusMillis(delays.nextLong(800, 6_000)) : at;
                out.add(new SmsMessage(at, sent, incoming, sb.toString(), true, c.isGroup() && incoming ? speaker.id() : null,
                        incoming ? SmsMessage.MessageStatus.RECEIVED : SmsMessage.MessageStatus.SENT, null, Origin.world(members.get(0).id())));
            }
            Map<Role, String> holders = new EnumMap<>(Role.class);
            cast.holders().forEach((role, person) -> holders.put(role, person.id()));
            return new FilledConversation(c.id(), c.situation(), c.group(), members.stream().map(WorldPerson::id).toList(), c.requires(),
                    out, false, start, events.stream().map(Event::id).toList(), Origin.world(members.get(0).id()), holders);
        }

        /**
         * The text of one slot in message {@code n}: a name as its writer's side would write it, a time as its note says.
         * {@code speaker} is the member who writes the message, null for the persona; {@code NAME_B} to {@code NAME_H} are
         * the members in order.
         */
        String value(String slot, PoolConversation c, int n, LocalDate day, WorldPerson speaker, List<WorldPerson> members, Cast cast) {
            boolean incoming = speaker != null;
            return switch (slot) {
                case "NAME_A" -> !incoming || speaker.addressesPersonaAs() == null || speaker.addressesPersonaAs().isBlank()
                        ? given(world.self()) : speaker.addressesPersonaAs().trim();
                case "NAME_B", "NAME_C", "NAME_D", "NAME_E", "NAME_F", "NAME_G", "NAME_H" -> {
                    WorldPerson named = members.get(slot.charAt(5) - 'B');
                    yield incoming ? given(named) : calledBy(named);
                }
                case "NAME_OTHER" -> cast.other();
                case "PLACE_CAFE" -> cast.cafe();
                case "PLACE_SHOP" -> cast.shop();
                case "SUPERMARKET" -> cast.supermarket();
                case "CITY" -> cast.city();
                case "DAY" -> lang.weekday(day.plusDays(note(c, n, "{DAY}").dayOffset()).getDayOfWeek());
                case "TIME" -> {
                    LocalTime at = note(c, n, "{TIME}").at();
                    yield String.format(java.util.Locale.ROOT, "%02d:%02d", at.getHour(), at.getMinute());
                }
                case "AMOUNT" -> pack.amount(Integer.parseInt(c.annotations().stream()
                        .filter(a -> a instanceof MoneyNote money && money.message() == n).map(a -> ((MoneyNote) a).value()).findFirst().orElseThrow()));
                default -> throw new IllegalStateException("the slot " + slot + " is never placed");
            };
        }

        /** The time note of message {@code n} for a phrase; the gate has found every phrase a note. */
        static TimeNote note(PoolConversation c, int n, String phrase) {
            return c.annotations().stream().filter(a -> a instanceof TimeNote t && t.message() == n && t.phrase().equals(phrase))
                    .map(a -> (TimeNote) a).findFirst().orElseThrow();
        }
    }
}
