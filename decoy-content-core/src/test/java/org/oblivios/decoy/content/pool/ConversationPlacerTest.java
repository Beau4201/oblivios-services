// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Period;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.ChronicleBuilder;
import org.oblivios.decoy.content.chronicle.DayKind;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.persona.PersonaProfile.JobKind;
import org.oblivios.decoy.content.persona.PersonaProfile.Transport;
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.persona.WorkPattern;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.style.StyleBook;
import org.oblivios.decoy.content.style.StyleVector;
import org.oblivios.decoy.content.style.StyleVector.Caps;
import org.oblivios.decoy.content.style.StyleVector.Length;
import org.oblivios.decoy.content.style.StyleVector.Punctuation;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldBuilder;
import org.oblivios.decoy.content.world.WorldPerson;

class ConversationPlacerTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final StyleVector NEUTRAL = new StyleVector(Register.NEUTRAL, Caps.STANDARD, Punctuation.FULL, 0, 1, Length.MEDIUM, 0, 0);

    /** One world and its frame chronicle: an office worker of Utrecht on Monday to Friday, nine to five. */
    private record Fixture(World world, Chronicle frame, DataSet data, Draws draws, StyleBook styles, LanguagePack lang, CountryPack pack) {
        LocalDate today() {
            return LocalDate.ofInstant(frame.now(), frame.zone());
        }

        ZoneId zone() {
            return frame.zone();
        }

        int age(WorldPerson p) {
            return Period.between(p.birthDate(), today()).getYears();
        }

        /** The people with a phone whose relation the placer gives conversations to, closest first. */
        List<WorldPerson> contacts() {
            return world.people().stream().filter(p -> p.phone() != null && ConversationPlacer.weight(p.relation()) > 0)
                    .sorted((a, b) -> Integer.compare(a.closeness(), b.closeness())).toList();
        }
    }

    private static Fixture fixture() {
        return fixture(List.of());
    }

    private static Fixture fixture(List<org.oblivios.decoy.content.persona.ChildAnswer> children) {
        PersonaInputs in = Profiles.inputs();
        PersonaInputs at = new PersonaInputs(in.givenName(), in.familyName(), "utrecht", in.countryCode(), in.zone(), in.locale());
        WorkPattern hours = new WorkPattern(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), LocalTime.of(9, 0), LocalTime.of(17, 0), false);
        PersonaProfile profile = PersonaProfile.builder(at).birthYear(1988).gender(Gender.FEMALE).languages(List.of("nl"))
                .transport(Transport.BIKE).children(children).activities(List.of()).job(JobKind.OFFICE).work(hours).build();
        CountryPack pack = Packs.load("NL").orElseThrow();
        Persona persona = TestSetup.derive(Seed.of(7, 7), profile, 2026);
        Draws draws = Draws.of(Seed.of(7, 8));
        DataSet data = DataSet.of("NL");
        World world = WorldBuilder.build(persona, pack, data, draws);
        List<MonthCount> counts = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            counts.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(17L - i), 60, 10, 8, 1_000_000L));
        }
        Chronicle frame = ChronicleBuilder.frame(persona, world, data,
                TestSetup.inputs(new VolumeCounts(counts), List.of(), List.of(), "AndroidWifi", null, null, NOW), draws);
        Map<String, StyleVector> towards = new HashMap<>();
        Map<String, StyleVector> theirs = new HashMap<>();
        world.people().forEach(p -> {
            towards.put(p.id(), NEUTRAL);
            theirs.put(p.id(), NEUTRAL);
        });
        return new Fixture(world, frame, data, draws, new StyleBook(NEUTRAL, towards, theirs), LanguagePack.of("nl"), pack);
    }

    /** A conversation of two sides that fit the persona and {@code other} exactly, three messages on two days. */
    private static PoolConversation conversation(Fixture f, String id, WorldPerson other, int format, List<Annotation> notes) {
        WorldPerson self = f.world().self();
        List<PoolSide> sides = List.of(
                new PoolSide('A', null, new AgeBand(f.age(self), f.age(self)), self.gender(), Register.NEUTRAL),
                new PoolSide('B', other.relation(), new AgeBand(f.age(other), f.age(other)), other.gender(), Register.NEUTRAL));
        List<PoolMessage> messages = List.of(new PoolMessage(0, 10 * 60 + 5, 'A', "tok1 {NAME_B}"),
                new PoolMessage(0, 10 * 60 + 9, 'B', "tok2 {NAME_A}"), new PoolMessage(1, 18 * 60 + 30, 'A', "tok3"));
        return new PoolConversation(id, "test-situation", "nl", null, sides, List.of("tok"), Set.of(), "", messages, format,
                format == 2 ? notes : List.of());
    }

    private static List<PoolConversation> many(Fixture f, WorldPerson other, int n, List<Annotation> notes) {
        List<PoolConversation> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(conversation(f, "nl-p-" + i, other, 2, notes));
        }
        return out;
    }

    private static LocalDate startDay(Fixture f, org.oblivios.decoy.content.surface.SmsMessage first, int messageDay) {
        return LocalDate.ofInstant(first.at(), f.zone()).minusDays(messageDay);
    }

    @Test
    void formatOneIsNeverPlaced() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                List.of(conversation(f, "nl-p-1", other, 1, List.of())), f.draws());
        assertTrue(placed.conversations().isEmpty(), "a format 1 conversation was placed");
    }

    @Test
    void startDayFitsTheDayNotes() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<Annotation> notes = List.of(new DayNote(1, Set.of(DayKind.WEEKEND), Set.of(), Set.of()));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 12, notes), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        for (FilledConversation c : placed.conversations()) {
            LocalDate day = startDay(f, c.messages().get(0), 0);
            assertTrue(day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY,
                    c.poolId() + " starts on " + day + ", a " + day.getDayOfWeek());
        }
    }

    @Test
    void bothSidesAreAvailable() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        EventNote meet = new EventNote(1, "e1", EventKind.MEETUP, List.of("B"), 'A', null, 1, LocalTime.of(12, 0), LocalTime.of(13, 0), Set.of());
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 12, List.of(meet)), f.draws());
        assertFalse(placed.events().isEmpty(), "no event was placed, so nothing was checked");
        for (Event e : placed.events()) {
            assertTrue(f.frame().availability().free(e.start(), e.end()), "the persona is busy during " + e.start() + " to " + e.end());
        }
    }

    /**
     * "I have to go to a customer at half past twelve": the persona is at work, which is the routine's own busy block.
     * Asking the persona to be free for it put such a conversation on the days without work (T-DAY-KIND).
     */
    @Test
    void anEventOfTheRoutineIsPlacedInItsOwnBlock() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        EventNote work = new EventNote(1, "k1", EventKind.WORK, List.of("A"), 'A', null, 0, LocalTime.of(12, 30), null, Set.of());
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 12, List.of(work)), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        for (FilledConversation c : placed.conversations()) {
            Instant at = startDay(f, c.messages().get(0), 0).atTime(12, 30).atZone(f.zone()).toInstant();
            assertEquals(Optional.of(EventKind.WORK), f.frame().availability().at(at).map(b -> b.kind()), c.poolId() + " at " + at);
        }
        assertTrue(placed.events().stream().noneMatch(e -> e.kind() == EventKind.WORK), "the routine's block is the event: a second one overlaps it");
    }

    @Test
    void aChildRunIsPlacedOnlyForAPersonaWhoMakesOne() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        EventNote run = new EventNote(1, "e1", EventKind.BRING_CHILD, List.of("A"), 'A', null, 0, LocalTime.of(20, 0), null, Set.of());
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 12, List.of(run)), f.draws());
        assertTrue(placed.conversations().isEmpty(), "this persona has no child: nobody brings one");
    }

    @Test
    void clockTimesStayAsWritten() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Map<String, PoolConversation> pool = new HashMap<>();
        many(f, other, 6, List.of()).forEach(c -> pool.put(c.id(), c));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), List.copyOf(pool.values()), f.draws());
        assertFalse(placed.conversations().isEmpty());
        for (FilledConversation c : placed.conversations()) {
            List<PoolMessage> written = pool.get(c.poolId()).messages();
            assertEquals(written.size(), c.messages().size());
            for (int i = 0; i < written.size(); i++) {
                LocalTime t = LocalTime.ofInstant(c.messages().get(i).at(), f.zone());
                assertEquals(written.get(i).minute(), t.getHour() * 60 + t.getMinute(), c.poolId() + " message " + (i + 1));
            }
        }
    }

    /** A phone logs a message to the millisecond; a whole minute for every message is what `G-CLOCK` reads as made. */
    @Test
    void placedMessagesCarrySecondsAndKeepTheirOrder() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 6, List.of()), f.draws());
        assertFalse(placed.conversations().isEmpty());
        int total = 0;
        int exact = 0;
        for (FilledConversation c : placed.conversations()) {
            Instant before = null;
            for (SmsMessage m : c.messages()) {
                total++;
                exact += m.at().getEpochSecond() % 60 == 0 && m.at().getNano() == 0 ? 1 : 0;
                assertTrue(before == null || !m.at().isBefore(before), c.poolId() + ": a message is dated before the one it follows");
                before = m.at();
            }
        }
        assertTrue(exact * 100 <= total * 5, exact + " of " + total + " placed messages are on an exact minute");
    }

    /** Nobody types and sends two messages within a second of each other (hostile reading, 2026-12-02: bursts 9 ms apart). */
    @Test
    void twoPlacedMessagesAreNeverLessThanTwoSecondsApart() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        PoolConversation base = conversation(f, "burst", other, 2, List.of());
        // five messages in two written minutes, three of them in the first: the places where a draw can land them close
        List<PoolMessage> burst = List.of(new PoolMessage(0, 600, 'A', "tok"), new PoolMessage(0, 600, 'B', "tok"),
                new PoolMessage(0, 600, 'A', "tok"), new PoolMessage(0, 601, 'B', "tok"), new PoolMessage(0, 601, 'A', "tok"));
        List<PoolConversation> pool = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            pool.add(withMessages(base, "burst-" + i, burst));
        }
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), pool, f.draws());
        int pairs = 0;
        for (FilledConversation c : placed.conversations()) {
            for (int i = 1; i < c.messages().size(); i++) {
                Instant before = c.messages().get(i - 1).at();
                Instant at = c.messages().get(i).at();
                pairs++;
                // a written minute that is already full to its last seconds spills into the next one: the gap holds always
                assertTrue(!at.isBefore(before.plusMillis(ConversationPlacer.MIN_GAP_MILLIS)),
                        c.poolId() + ": messages " + before + " and " + at + " are under " + ConversationPlacer.MIN_GAP_MILLIS + " ms apart");
                // and no message is clamped to the last millisecond of its minute (hostile reading 2026-12-03: .999 twice in one thread)
                assertNotEquals(59_999, Math.floorMod(at.toEpochMilli(), 60_000), c.poolId() + ": " + at + " is on the last millisecond of its minute");
            }
        }
        assertTrue(pairs >= 8, "too few pairs to judge: " + pairs);
    }

    @Test
    void eventsOfConversationsEnterTheChronicle() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        EventNote meet = new EventNote(1, "e1", EventKind.MEETUP, List.of("B"), 'A', null, 1, LocalTime.of(12, 0), LocalTime.of(13, 0), Set.of());
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 6, List.of(meet)), f.draws());
        assertFalse(placed.events().isEmpty());
        Chronicle whole = ChronicleBuilder.complete(f.frame(), placed.events(), f.world(), f.data(), f.draws());
        for (Event e : placed.events()) {
            assertEquals(Event.Layer.CONVERSATION, e.layer());
            assertEquals(EventKind.MEETUP, e.kind());
            assertEquals(List.of(other.id()), e.people());
            assertTrue(whole.event(e.id()).isPresent(), "the chronicle lacks " + e.id());
        }
    }

    /** A payment in a conversation is for the purchase made before it there, or S-CAUSE finds a payment text without one. */
    @Test
    void aPaymentIsCausedByThePurchaseBeforeItInItsConversation() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        EventNote booking = new EventNote(1, "bk1", EventKind.BOOKING, List.of("B"), 'B', null, 0, LocalTime.of(12, 0), null, Set.of());
        EventNote early = new EventNote(1, "bk0", EventKind.BOOKING, List.of("B"), 'B', null, 0, LocalTime.of(11, 0), null, Set.of());
        EventNote paid = new EventNote(2, "p1", EventKind.PAYMENT, List.of("A"), 'A', null, 0, LocalTime.of(12, 30), null, Set.of(Trace.PAYMENT_SMS));
        EventNote before = new EventNote(2, "p0", EventKind.PAYMENT, List.of("A"), 'A', null, 0, LocalTime.of(10, 0), null, Set.of(Trace.PAYMENT_SMS));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                many(f, other, 12, List.of(early, booking, paid, before)), f.draws());
        List<Event> payments = placed.events().stream().filter(e -> e.kind() == EventKind.PAYMENT).toList();
        assertFalse(payments.isEmpty(), "no payment was placed, so nothing was checked");
        for (Event e : payments) {
            String conv = e.id().substring(0, e.id().lastIndexOf(':') + 1);
            // the nearest purchase before it; a payment before every purchase has none, and keeps its world origin
            Origin want = e.id().endsWith(":p1") ? Origin.event(conv + "bk1") : e.origin();
            assertEquals(want, e.origin(), e.id());
            if (e.id().endsWith(":p0")) {
                assertEquals(Origin.Kind.WORLD, e.origin().kind(), "a payment before its purchase was given that cause");
            }
        }
    }

    /** The conversation of {@link #conversation}, with the three texts given. */
    private static PoolConversation withTexts(Fixture f, String id, WorldPerson other, List<String> texts, List<Annotation> notes) {
        PoolConversation base = conversation(f, id, other, 2, notes);
        List<PoolMessage> messages = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            PoolMessage m = base.messages().get(i);
            messages.add(new PoolMessage(m.day(), m.minute(), m.side(), texts.get(i)));
        }
        return new PoolConversation(id, base.situation(), "nl", null, base.sides(), base.topics(), Set.of(), "", messages, 2, notes);
    }

    private static List<PoolConversation> manyWith(Fixture f, WorldPerson other, int n, List<String> texts, List<Annotation> notes) {
        List<PoolConversation> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(withTexts(f, "nl-w-" + i, other, texts, notes));
        }
        return out;
    }

    private static String given(WorldPerson p) {
        return p.given().trim().split("\\s+")[0];
    }

    private static String calledBy(WorldPerson p) {
        return p.addressedAs() == null || p.addressedAs().isBlank() ? given(p) : p.addressedAs().trim();
    }

    private static Role roleOf(Relation r) {
        return switch (r) {
            case PARENT -> Role.PARENT;
            case SIBLING -> Role.SIBLING;
            case PARTNER -> Role.PARTNER;
            case CHILD -> Role.OWN_CHILD;
            case FRIEND, BEST_FRIEND, OLD_FRIEND -> Role.MUTUAL_FRIEND;
            case COLLEAGUE, MANAGER, REPORT -> Role.COLLEAGUE;
            case STEP_PARENT, GRANDPARENT, IN_LAW, RELATIVE -> Role.OTHER_RELATIVE;
            default -> null;
        };
    }

    @Test
    void slotsTakeTheEventValues() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<Annotation> notes = List.of(new TimeNote(1, "{DAY}", 1, null), new TimeNote(1, "{TIME}", 1, LocalTime.of(12, 0)),
                new EventNote(1, "e1", EventKind.MEETUP, List.of("B"), 'A', null, 1, LocalTime.of(12, 0), LocalTime.of(13, 0), Set.of()));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 12, List.of("tok {DAY} tok {TIME}", "tok", "tok"), notes), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        for (FilledConversation c : placed.conversations()) {
            LocalDate start = LocalDate.ofInstant(c.messages().get(0).at(), f.zone());
            assertEquals("tok " + f.lang().weekday(start.plusDays(1).getDayOfWeek()) + " tok 12:00", c.messages().get(0).body());
        }
    }

    @Test
    void rolesNameWhoHoldsTheRole() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<String> texts = List.of("tok {NAME_OTHER}", "tok", "tok");
        // the persona has no child: nobody holds the role and the conversation is not placed
        List<Annotation> child = List.of(new RoleNote(1, Slot.NAME_OTHER, Role.OWN_CHILD));
        Placed none = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), manyWith(f, other, 6, texts, child), f.draws());
        assertTrue(none.conversations().isEmpty(), "a role without a holder was filled");
        // a role that somebody holds: the name is theirs
        WorldPerson holder = f.world().people().stream().filter(p -> !p.id().equals(other.id()) && roleOf(p.relation()) != null
                && roleOf(p.relation()) != Role.OWN_CHILD).findFirst().orElseThrow(() -> new AssertionError("the world has no other person with a role"));
        Role role = roleOf(holder.relation());
        Set<String> names = new java.util.HashSet<>();
        f.world().people().stream().filter(p -> !p.id().equals(other.id()) && roleOf(p.relation()) == role)
                .forEach(p -> names.add("tok " + calledBy(p)));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 6, texts, List.of(new RoleNote(1, Slot.NAME_OTHER, role))), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed for the role " + role);
        for (FilledConversation c : placed.conversations()) {
            assertTrue(names.contains(c.messages().get(0).body()), c.messages().get(0).body() + " is no holder of " + role);
        }
    }

    @Test
    void formsOfAddressFillNameSlots() {
        Fixture f = fixture();
        WorldPerson parent = f.contacts().stream().filter(p -> p.relation() == Relation.PARENT && p.addressedAs() != null
                && !p.addressedAs().isBlank()).findFirst().orElseThrow(() -> new AssertionError("the world has no parent that is addressed"));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, parent, 6, List.of("tok {NAME_B}", "tok {NAME_A}", "tok"), List.of()), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        String back = parent.addressesPersonaAs() == null || parent.addressesPersonaAs().isBlank()
                ? given(f.world().self()) : parent.addressesPersonaAs().trim();
        for (FilledConversation c : placed.conversations()) {
            assertEquals("tok " + parent.addressedAs().trim(), c.messages().get(0).body());
            assertEquals("tok " + back, c.messages().get(1).body());
        }
    }

    @Test
    void placeCitySupermarketAndAmountSlotsAreFilled() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 8, List.of("tok {PLACE_CAFE} {CITY}", "tok {AMOUNT}", "tok {SUPERMARKET} {PLACE_SHOP}"),
                        List.of(new MoneyNote(2, "25", 'A', "B"))), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        Set<String> cafes = new java.util.HashSet<>();
        f.world().places().stream().filter(p -> p.kind() == org.oblivios.decoy.content.story.PlaceKind.CAFE).forEach(p -> cafes.add(p.name()));
        String city = f.world().place(WorldBuilder.HOME).orElseThrow().municipality();
        for (FilledConversation c : placed.conversations()) {
            c.messages().forEach(m -> assertFalse(m.body().contains("{"), "a slot is left in " + m.body()));
            assertTrue(cafes.stream().anyMatch(n -> c.messages().get(0).body().equals("tok " + n + " " + city)), c.messages().get(0).body());
            assertEquals("tok " + f.pack().amount(25), c.messages().get(1).body());
        }
    }

    @Test
    void aClubSlotIsNeverPlaced() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 6, List.of("tok {CLUB}", "tok", "tok"), List.of()), f.draws());
        assertTrue(placed.conversations().isEmpty(), "a club slot was filled");
    }

    private static FilledConversation withBodies(FilledConversation c, java.util.function.UnaryOperator<String> change) {
        List<org.oblivios.decoy.content.surface.SmsMessage> out = new ArrayList<>();
        for (org.oblivios.decoy.content.surface.SmsMessage m : c.messages()) {
            out.add(new org.oblivios.decoy.content.surface.SmsMessage(m.at(), m.sent(), m.incoming(), change.apply(m.body()), m.read(),
                    m.from(), m.status(), m.mediaKey(), m.origin()));
        }
        return c.with(out, true);
    }

    @Test
    void rewriteKeepsTheAnnotations() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<Annotation> notes = List.of(new MoneyNote(2, "25", 'A', "B"));
        List<String> texts = List.of("tok", "tok {AMOUNT}", "tok");
        Rewriter keeps = (c, owner, others, language) -> withBodies(c, b -> b + "!");
        Placed ok = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), manyWith(f, other, 6, texts, notes),
                f.draws(), keeps, null);
        assertFalse(ok.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        for (FilledConversation c : ok.conversations()) {
            assertTrue(c.rewritten(), "a placed conversation is not rewritten");
            assertEquals("tok " + f.pack().amount(25) + "!", c.messages().get(1).body());
        }
        // a rewrite that loses the amount is not placed, and its events do not enter the chronicle
        Rewriter loses = (c, owner, others, language) -> withBodies(c, b -> "tok");
        Placed lost = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), manyWith(f, other, 6, texts, notes),
                f.draws(), loses, null);
        assertTrue(lost.conversations().isEmpty(), "a rewrite that lost the amount was placed");
        assertTrue(lost.events().isEmpty());
    }

    @Test
    void theRewriterGetsTheStylesOfTheWriters() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<StyleVector> seen = new ArrayList<>();
        Rewriter spy = (c, owner, others, language) -> {
            seen.add(owner);
            seen.addAll(others);
            assertEquals("nl", language);
            return withBodies(c, b -> b);
        };
        ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 3, List.of()), f.draws(), spy, null);
        assertFalse(seen.isEmpty());
        assertEquals(f.styles().personaTowards().get(other.id()), seen.get(0));
        assertEquals(f.styles().contacts().get(other.id()), seen.get(1));
    }

    @Test
    void aRejectedConversationIsReplacedAndLeavesNoEvent() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        EventNote meet = new EventNote(1, "e1", EventKind.MEETUP, List.of("B"), 'A', null, 1, LocalTime.of(12, 0), LocalTime.of(13, 0), Set.of());
        List<PoolConversation> pool = many(f, other, 12, List.of(meet));
        Judge noZero = (c, self, others) -> new Judge.Verdict(!c.poolId().endsWith("-0"), "rejected for the test");
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), pool, f.draws(),
                (c, owner, others, language) -> withBodies(c, b -> b), noZero);
        assertFalse(placed.conversations().isEmpty());
        assertTrue(placed.conversations().stream().noneMatch(c -> c.poolId().endsWith("-0")), "the rejected conversation was placed");
        assertTrue(placed.events().stream().noneMatch(e -> e.id().startsWith("conv:nl-p-0:")), "its event stayed in the chronicle");
        assertEquals(placed.conversations().size(), placed.events().size(), "one event per placed conversation");
    }

    @Test
    void theJudgeIsAskedAtMostFourTimesPerPlace() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        int[] calls = {0};
        Judge never = (c, self, others) -> {
            calls[0]++;
            return new Judge.Verdict(false, "never");
        };
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 200, List.of()),
                f.draws(), (c, owner, others, language) -> withBodies(c, b -> b), never);
        assertTrue(placed.conversations().isEmpty());
        assertTrue(calls[0] > 0, "the judge was never asked");
        int places = placed.unfilled().stream().filter(u -> u.startsWith(other.id() + " "))
                .mapToInt(u -> Integer.parseInt(u.replaceAll(".* of (\\d+) places filled", "$1"))).sum();
        int reservePlaces = ConversationPlacer.weight(other.relation()) >= 2 ? 1 : 0; // the reserve is one place of its own
        assertTrue(calls[0] <= 4 * (places + reservePlaces), calls[0] + " calls for " + places + " places and " + reservePlaces + " of the reserve");
    }

    private static final EventNote PHOTO_EVENT = new EventNote(1, "e1", EventKind.MEETUP, List.of("B"), 'A', null, 0, LocalTime.of(12, 0),
            LocalTime.of(13, 0), Set.of(Trace.PHOTO));

    @Test
    void photoMarkerBecomesAnMms() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<Annotation> notes = List.of(new MediaNote(1, MediaNote.Kind.PHOTO, 'A', "e1"), PHOTO_EVENT, new MediaNote(3, MediaNote.Kind.STICKER, 'A', null));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 12, List.of("tok [photo]", "tok", "[sticker]"), notes), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        for (FilledConversation c : placed.conversations()) {
            String event = "conv:" + c.poolId() + ":e1";
            assertEquals("tok", c.messages().get(0).body());
            assertEquals(event, c.messages().get(0).mediaKey());
            assertTrue(placed.events().stream().anyMatch(e -> e.id().equals(event)), "the picture belongs to no event of the chronicle");
            assertEquals("tok", c.messages().get(1).body());
            assertEquals(null, c.messages().get(1).mediaKey());
            assertEquals("", c.messages().get(2).body(), "a sticker alone leaves an empty body");
            assertEquals("sticker:" + c.poolId() + ":3", c.messages().get(2).mediaKey());
        }
    }

    @Test
    void theRewriteAndTheJudgeStillSeeTheMarker() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<Annotation> notes = List.of(new MediaNote(1, MediaNote.Kind.PHOTO, 'A', "e1"), PHOTO_EVENT);
        List<String> judged = new ArrayList<>();
        Judge spy = (c, self, others) -> {
            judged.add(c.messages().get(0).body());
            return new Judge.Verdict(true, "");
        };
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 6, List.of("tok [photo]", "tok", "tok"), notes), f.draws(), (c, owner, others, language) -> withBodies(c, b -> b), spy);
        assertFalse(placed.conversations().isEmpty());
        assertTrue(judged.stream().allMatch(b -> b.equals("tok [photo]")), judged.toString());
    }

    @Test
    void aLinkIsNeverPlaced() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 6, List.of("tok [link]", "tok", "tok"), List.of(new MediaNote(1, MediaNote.Kind.LINK, 'A', null))), f.draws());
        assertTrue(placed.conversations().isEmpty(), "a link was placed with no address to show");
    }

    @Test
    void aLastingChangeIsNeverPlaced() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 6, List.of("tok", "tok", "tok"), List.of(new ChangeNote(1, "MOVE", "A"))), f.draws());
        assertTrue(placed.conversations().isEmpty(), "a change of life was placed that the chronicle does not hold");
    }

    @Test
    void aPlacedConversationRecordsItsStartDayEventsAndOrigin() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 8, List.of(PHOTO_EVENT)), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        for (FilledConversation c : placed.conversations()) {
            assertEquals(startDay(f, c.messages().get(0), 0), c.startDay());
            assertEquals(List.of("conv:" + c.poolId() + ":e1"), c.eventIds());
            assertEquals(Origin.world(other.id()), c.origin());
        }
    }

    @Test
    void theCastRecordsWhoHoldsEachRole() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        WorldPerson holder = f.world().people().stream().filter(p -> !p.id().equals(other.id()) && roleOf(p.relation()) != null
                && roleOf(p.relation()) != Role.OWN_CHILD).findFirst().orElseThrow(() -> new AssertionError("the world has no other person with a role"));
        Role role = roleOf(holder.relation());
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 6, List.of("tok {NAME_OTHER}", "tok", "tok"), List.of(new RoleNote(1, Slot.NAME_OTHER, role))), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        for (FilledConversation c : placed.conversations()) {
            assertEquals(Set.of(role), c.cast().keySet());
            WorldPerson named = f.world().person(c.cast().get(role)).orElseThrow();
            assertTrue(ConversationPlacer.holds(role, named), named.id() + " does not hold " + role);
        }
    }

    @Test
    void unfilledPlacesAreReported() {
        Fixture f = fixture();
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), List.of(), f.draws());
        assertTrue(placed.conversations().isEmpty());
        assertEquals(f.contacts().size(), placed.unfilled().stream().filter(u -> !u.startsWith("groups:")).count(),
                "one entry per contact that is owed conversations");
        for (WorldPerson p : f.contacts()) {
            assertTrue(placed.unfilled().stream().anyMatch(u -> u.startsWith(p.id() + " ")), p.id() + " is not reported");
        }
    }

    /** Plan Task 27: an empty place says who it is for, so that the writer can be briefed for exactly it. */
    @Test
    void anEmptyPlaceSaysWhoItIsFor() {
        Fixture f = fixture();
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), List.of(), f.draws());
        Supply supply = placed.supply();
        assertEquals(0, supply.pool());
        assertEquals(f.contacts().size(), supply.demand().size(), "one demand per contact that is owed conversations");
        WorldPerson first = f.contacts().get(0);
        Demand d = supply.demand().stream().filter(x -> x.contact().equals(first.id())).findFirst().orElseThrow();
        assertEquals(first.relation(), d.relation());
        assertEquals(f.age(first), d.contactAge());
        assertEquals(first.gender(), d.contactGender());
        assertEquals(Register.NEUTRAL, d.contactRegister());
        assertEquals(f.age(f.world().self()), d.ownAge());
        assertEquals(f.world().self().gender(), d.ownGender());
        assertEquals(Register.NEUTRAL, d.ownRegister());
        assertTrue(d.missing() >= 1);
        assertEquals(0, d.ofRelation());
        assertTrue(d.dayKinds().containsAll(Set.of(DayKind.WORKDAY, DayKind.WEEKEND)), "an office worker has workdays and weekends: " + d.dayKinds());
    }

    @Test
    void aDemandHoldsOnlyTheDayKindsTheChronicleHas() {
        Fixture f = fixture();
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), List.of(), f.draws());
        // this persona has no school and no child to bring: a conversation of a school day is no use to it
        for (Demand d : placed.supply().demand()) {
            assertFalse(d.dayKinds().contains(DayKind.SCHOOL_DAY), d.contact());
        }
    }

    @Test
    void theSupplyEndsWhereTheFiltersEndIt() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<PoolConversation> pool = many(f, other, 3, List.of());
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), pool, f.draws());
        assertEquals(3, placed.supply().pool());
        assertEquals(3, placed.supply().eligible());
        List<Demand> elsewhere = placed.supply().demand().stream().filter(d -> d.relation() != other.relation()).toList();
        assertFalse(elsewhere.isEmpty(), "no contact of another relation was left without a conversation, so nothing was checked");
        for (Demand d : elsewhere) {
            assertEquals(0, d.ofRelation(), d.contact() + " of another relation than the pool's");
            assertEquals(0, d.fitting(), d.contact());
        }
        for (Demand d : placed.supply().demand()) {
            if (d.relation() == other.relation()) {
                assertEquals(3, d.ofRelation(), d.contact());
                assertTrue(d.fitting() <= 3, d.contact());
            }
        }
    }

    @Test
    void aConversationIsCountedUnderTheFirstCheckItFails() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        PoolConversation good = conversation(f, "nl-p-1", other, 2, List.of());
        PoolConversation old = conversation(f, "nl-p-2", other, 1, List.of());
        PoolConversation english = new PoolConversation("en-p-3", good.situation(), "en", null, good.sides(), good.topics(), Set.of(), "",
                good.messages(), 2, List.of());
        PoolConversation needsACar = new PoolConversation("nl-p-4", good.situation(), "nl", null, good.sides(), good.topics(),
                Set.of(PersonaProfile.Fact.CAR), "", good.messages(), 2, List.of());
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), List.of(good, old, english, needsACar), f.draws());
        Supply s = placed.supply();
        assertEquals(4, s.pool());
        assertEquals(1, s.eligible());
        assertEquals(Map.of("format", 1, "language", 1, "facts", 1), s.ineligible());
    }

    private record Circle(GroupKind kind, List<WorldPerson> members) {}

    /** A kind of group and two people of the world, with a phone, who may belong to it. */
    private static Circle circle(Fixture f) {
        for (GroupKind kind : List.of(GroupKind.FAMILY, GroupKind.WORK_TEAM, GroupKind.HOUSEHOLD, GroupKind.SIBLINGS, GroupKind.NEIGHBOURHOOD)) {
            List<WorldPerson> allowed = f.world().people().stream().filter(p -> p.phone() != null && ConversationPlacer.allowed(kind, p)).toList();
            if (allowed.size() >= 2) {
                return new Circle(kind, allowed.subList(0, 2));
            }
        }
        throw new AssertionError("the world has no two people for a group");
    }

    /** A group conversation whose sides fit the persona and the members exactly; message {@code i} is written by side B, C, ... in turn. */
    private static PoolConversation group(Fixture f, String id, Circle circle, List<String> texts, List<Annotation> notes) {
        WorldPerson self = f.world().self();
        List<PoolSide> sides = new ArrayList<>();
        sides.add(new PoolSide('A', null, new AgeBand(f.age(self), f.age(self)), self.gender(), Register.NEUTRAL));
        for (int i = 0; i < circle.members().size(); i++) {
            WorldPerson m = circle.members().get(i);
            sides.add(new PoolSide((char) ('B' + i), m.relation(), new AgeBand(f.age(m), f.age(m)), m.gender(), Register.NEUTRAL));
        }
        List<PoolMessage> messages = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            char side = i == 0 ? 'A' : (char) ('B' + (i - 1) % circle.members().size());
            messages.add(new PoolMessage(i / 2, 10 * 60 + 5 * i, side, texts.get(i)));
        }
        return new PoolConversation(id, "test-situation", "nl", circle.kind(), sides, List.of("tok"), Set.of(), "", messages, 2, notes);
    }

    private static List<PoolConversation> groups(Fixture f, Circle circle, int n, List<String> texts, List<Annotation> notes) {
        List<PoolConversation> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(group(f, "nl-g-" + i, circle, texts, notes));
        }
        return out;
    }

    private static final List<String> GROUP_TEXTS = List.of("tok {NAME_B} {NAME_C}", "tok {NAME_A} {NAME_C}", "tok {NAME_A} {NAME_B}");

    private static CountryPack packWithGroups(int min, int max) throws java.io.IOException {
        java.util.Properties p = new java.util.Properties();
        for (String code : List.of("XX", "NL")) {
            try (java.io.InputStream in = Packs.class.getResourceAsStream("/org/oblivios/decoy/content/data/country/" + code + ".properties")) {
                p.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        p.setProperty("mms.groups", min + "-" + max);
        return new org.oblivios.decoy.content.country.DataPack(p);
    }

    private static List<FilledConversation> groupsOf(Placed placed) {
        return placed.conversations().stream().filter(c -> c.group() != null).toList();
    }

    @Test
    void groupMembersAreOfTheKind() throws java.io.IOException {
        Fixture f = fixture();
        Circle circle = circle(f);
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), packWithGroups(1, 1),
                groups(f, circle, 3, GROUP_TEXTS, List.of()), f.draws());
        assertEquals(1, groupsOf(placed).size());
        FilledConversation g = groupsOf(placed).get(0);
        assertEquals(2, new java.util.HashSet<>(g.contactIds()).size(), "two different members");
        for (String id : g.contactIds()) {
            assertTrue(ConversationPlacer.allowed(circle.kind(), f.world().person(id).orElseThrow()), id + " is no member of a " + circle.kind());
        }
    }

    @Test
    void aGroupWhoseKindDoesNotAllowItsSidesIsNotPlaced() throws java.io.IOException {
        Fixture f = fixture();
        Circle circle = circle(f);
        Circle wrong = new Circle(circle.kind() == GroupKind.SPORT_TEAM ? GroupKind.CLASS : GroupKind.SPORT_TEAM, circle.members());
        assertTrue(circle.members().stream().noneMatch(p -> ConversationPlacer.allowed(wrong.kind(), p)), "the test needs a kind that excludes them");
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), packWithGroups(1, 1),
                groups(f, wrong, 3, GROUP_TEXTS, List.of()), f.draws());
        assertTrue(groupsOf(placed).isEmpty(), "a group took members its kind does not allow");
    }

    @Test
    void groupCountFollowsThePack() throws java.io.IOException {
        Fixture f = fixture();
        Circle circle = circle(f);
        PoolConversation other = group(f, "nl-h-0", circle, GROUP_TEXTS, List.of());
        assertEquals(0, groupsOf(ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), packWithGroups(0, 0),
                List.of(other), f.draws())).size());
        assertEquals(1, groupsOf(ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), packWithGroups(1, 1),
                List.of(other), f.draws())).size());
    }

    @Test
    void aSecondGroupOfTheSameMembersIsNotPlaced() throws java.io.IOException {
        Fixture f = fixture();
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), packWithGroups(2, 2),
                groups(f, circle(f), 5, GROUP_TEXTS, List.of()), f.draws());
        assertEquals(1, groupsOf(placed).size(), "one set of recipients is one thread on a phone");
        assertTrue(placed.unfilled().contains("groups: 1 of 2 places filled"), placed.unfilled().toString());
    }

    @Test
    void groupNamesAndSendersFollowTheSides() throws java.io.IOException {
        Fixture f = fixture();
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), packWithGroups(1, 1),
                groups(f, circle(f), 1, GROUP_TEXTS, List.of()), f.draws());
        FilledConversation g = groupsOf(placed).get(0);
        WorldPerson b = f.world().person(g.contactIds().get(0)).orElseThrow();
        WorldPerson c = f.world().person(g.contactIds().get(1)).orElseThrow();
        String back = b.addressesPersonaAs() == null || b.addressesPersonaAs().isBlank() ? given(f.world().self()) : b.addressesPersonaAs().trim();
        assertEquals("tok " + calledBy(b) + " " + calledBy(c), g.messages().get(0).body());
        assertEquals("tok " + back + " " + given(c), g.messages().get(1).body());
        assertEquals(null, g.messages().get(0).from(), "the persona's own message has no member");
        assertEquals(b.id(), g.messages().get(1).from());
        assertEquals(c.id(), g.messages().get(2).from());
    }

    @Test
    void aGroupEventNamesItsMembers() throws java.io.IOException {
        Fixture f = fixture();
        List<Annotation> notes = List.of(new EventNote(1, "e1", EventKind.MEETUP, List.of("B", "C"), 'A', null, 1, LocalTime.of(12, 0),
                LocalTime.of(13, 0), Set.of()));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), packWithGroups(1, 1),
                groups(f, circle(f), 1, GROUP_TEXTS, notes), f.draws());
        assertEquals(1, groupsOf(placed).size(), "nothing was placed, so nothing was checked");
        assertEquals(1, placed.events().size());
        assertEquals(groupsOf(placed).get(0).contactIds(), placed.events().get(0).people());
    }

    @Test
    void aNameOfASideTheConversationLacksIsNeverPlaced() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 6, List.of("tok {NAME_C}", "tok", "tok"), List.of()), f.draws());
        assertTrue(placed.conversations().isEmpty(), "a one-to-one conversation named a third side");
    }

    @Test
    void theReserveHoldsOnlyConversationsNoDateCanContradict() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().stream().filter(p -> ConversationPlacer.weight(p.relation()) >= 2).findFirst().orElseThrow();
        List<PoolConversation> pool = new ArrayList<>(many(f, other, 12, List.of()));
        for (int i = 0; i < 12; i++) {
            pool.add(conversation(f, "nl-d-" + i, other, 2, List.of(new DayNote(1, Set.of(DayKind.ANY), Set.of(), Set.of()))));
        }
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), pool, f.draws());
        assertEquals(1, placed.reserve().size(), "one reserve conversation for the contact");
        FilledConversation kept = placed.reserve().get(0);
        assertTrue(kept.poolId().startsWith("nl-p-"), kept.poolId() + " carries a date note");
        assertTrue(kept.eventIds().isEmpty());
        assertTrue(placed.conversations().stream().noneMatch(c -> c.poolId().equals(kept.poolId())), "the reserve is no thread");
        assertEquals(List.of(other.id()), kept.contactIds());
    }

    @Test
    void aReserveNeedsAConversationWithoutDates() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().stream().filter(p -> ConversationPlacer.weight(p.relation()) >= 2).findFirst().orElseThrow();
        List<PoolConversation> dated = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            dated.add(conversation(f, "nl-d-" + i, other, 2, List.of(new DayNote(1, Set.of(DayKind.ANY), Set.of(), Set.of()))));
        }
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), dated, f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        assertTrue(placed.reserve().isEmpty(), "a conversation with a day note went to the reserve");
    }

    @Test
    void aReserveNeverRepeatsAThreadConversation() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().stream().filter(p -> ConversationPlacer.weight(p.relation()) >= 2).findFirst().orElseThrow();
        // one conversation: the thread of the contact takes it, so nothing is left for the reserve
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 1, List.of()), f.draws());
        assertEquals(1, placed.conversations().size());
        assertTrue(placed.reserve().isEmpty(), "the reserve repeated a conversation of the thread");
    }

    private static Placed placeWith(Fixture f, Leanings leanings, StyleBook styles, List<PoolConversation> pool, Draws draws) {
        return ConversationPlacer.place(f.world(), f.frame(), styles, f.lang(), f.pack(), pool, draws, leanings, null, null);
    }

    private static Leanings leanings(PersonaProfile.Texting texting, Set<String> interests, Set<PersonaProfile.Fact> facts, String mix) {
        return new Leanings(texting, interests, facts, mix);
    }

    private static PoolConversation presuming(PoolConversation c, Set<PersonaProfile.Fact> requires, String mix, List<String> topics) {
        return new PoolConversation(c.id(), c.situation(), c.language(), c.group(), c.sides(), topics, requires, mix, c.messages(), 2,
                c.annotations());
    }

    /** The places the contacts are owed, summed from the report of an empty pool. */
    private static int owed(Placed placed) {
        return placed.unfilled().stream().filter(u -> !u.startsWith("groups:"))
                .mapToInt(u -> Integer.parseInt(u.replaceAll(".* of (\\d+) places filled", "$1"))).sum();
    }

    @Test
    void textingScalesWhatEachContactIsOwed() {
        Fixture f = fixture();
        int low = owed(placeWith(f, leanings(PersonaProfile.Texting.LOW, Set.of(), Set.of(), null), f.styles(), List.of(), f.draws()));
        int high = owed(placeWith(f, leanings(PersonaProfile.Texting.HIGH, Set.of(), Set.of(), null), f.styles(), List.of(), f.draws()));
        assertTrue(high > low, "a persona who texts a lot is owed " + high + " places, one who texts little " + low);
    }

    @Test
    void aConversationMayPresumeOnlyFactsThePersonaHas() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<PoolConversation> pool = many(f, other, 6, List.of()).stream()
                .map(c -> presuming(c, Set.of(PersonaProfile.Fact.DOG), "", c.topics())).toList();
        assertTrue(placeWith(f, Leanings.NONE, f.styles(), pool, f.draws()).conversations().isEmpty(), "a fact the persona lacks was presumed");
        assertFalse(placeWith(f, leanings(PersonaProfile.Texting.MEDIUM, Set.of(), Set.of(PersonaProfile.Fact.DOG), null), f.styles(), pool,
                f.draws()).conversations().isEmpty(), "nothing was placed for a persona with the fact");
    }

    // ---- what a conversation needs of the persona (ADR-404) ----

    private static NeedNote need(NeedNote.Kind kind, String value) {
        return new NeedNote(1, kind, value, null, 0);
    }

    private static boolean placed(Fixture f, Set<PersonaProfile.Fact> facts, List<String> texts, Annotation... notes) {
        List<PoolConversation> pool = manyWith(f, f.contacts().get(0), 6, texts, List.of(notes));
        return !placeWith(f, leanings(PersonaProfile.Texting.MEDIUM, Set.of(), facts, null), f.styles(), pool, f.draws())
                .conversations().isEmpty();
    }

    @Test
    void aNeedTheOwnerDoesNotMeetKeepsTheConversationOut() {
        Fixture f = fixture();
        List<String> texts = List.of("tok", "tok", "tok");
        assertTrue(placed(f, Set.of(), texts), "the control conversation was not placed");
        for (String never : List.of("SHOP_KIND", "FAITH", "MESSENGER", "INTRODUCTION")) {
            assertFalse(placed(f, Set.of(), texts, need(NeedNote.Kind.NEVER, never)), never);
        }
        NeedNote own = need(NeedNote.Kind.FACT, "SELF_EMPLOYED");
        assertFalse(placed(f, Set.of(PersonaProfile.Fact.WORKS), texts, own), "a fact the persona lacks");
        assertTrue(placed(f, Set.of(PersonaProfile.Fact.WORKS, PersonaProfile.Fact.SELF_EMPLOYED), texts, own));
        NeedNote boss = need(NeedNote.Kind.BOSS, "yes");
        assertTrue(placed(f, Set.of(PersonaProfile.Fact.WORKS), texts, boss));
        assertFalse(placed(f, Set.of(), texts, boss), "a boss for a persona without paid work");
        assertFalse(placed(f, Set.of(PersonaProfile.Fact.WORKS, PersonaProfile.Fact.SELF_EMPLOYED), texts, boss),
                "a boss for a persona who works for their own account");
    }

    @Test
    void aChildNeedHoldsTheAgeOfTheChildItNames() {
        assertFalse(placed(fixture(), Set.of(), List.of("tok", "tok", "tok"), need(NeedNote.Kind.CHILD, "0")), "no child");
        Fixture f = fixture(List.of(new org.oblivios.decoy.content.persona.ChildAnswer(3, null, "Kleintje", null, null),
                new org.oblivios.decoy.content.persona.ChildAnswer(10, null, "Groot", null, null)));
        List<String> texts = List.of("tok", "tok", "tok");
        assertTrue(placed(f, Set.of(), texts, need(NeedNote.Kind.CHILD, "9")));
        assertFalse(placed(f, Set.of(), texts, need(NeedNote.Kind.CHILD, "15")), "no child is 15");
        List<PoolConversation> pool = manyWith(f, f.contacts().get(0), 6, List.of("tok {NAME_OTHER}", "tok", "tok"),
                List.of(new RoleNote(1, Slot.NAME_OTHER, Role.OWN_CHILD), need(NeedNote.Kind.CHILD, "8")));
        Placed named = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), pool, f.draws());
        assertFalse(named.conversations().isEmpty());
        for (FilledConversation c : named.conversations()) {
            assertTrue(c.messages().get(0).body().contains("Groot"), c.messages().get(0).body());
        }
    }

    @Test
    void anEventOutsideThePartOfTheDayItsWordsNameIsNotPlaced() {
        Fixture f = fixture();
        List<String> texts = List.of("tok", "tok", "tok");
        NeedNote evening = new NeedNote(1, NeedNote.Kind.PART, "EVENING", "e1", 0);
        assertFalse(placed(f, Set.of(), texts, meetupAt(LocalTime.of(10, 0)), evening), "an evening meeting at 10:00");
        assertTrue(placed(f, Set.of(), texts, meetupAt(LocalTime.of(19, 0)), evening));
        NeedNote night = new NeedNote(1, NeedNote.Kind.PART, "NIGHT", "e1", 0);
        assertFalse(placed(f, Set.of(), texts, meetupAt(LocalTime.of(19, 0)), night));
    }

    private static EventNote meetupAt(LocalTime at) {
        return new EventNote(1, "e1", EventKind.MEETUP, List.of("A", "B"), '\0', null, 1, at, null, Set.of());
    }

    @Test
    void aWeekdayTheTextNamesIsTheWeekdayOfThatDay() {
        Fixture f = fixture();
        List<PoolConversation> pool = manyWith(f, f.contacts().get(0), 6, List.of("tok", "tok", "tok"),
                List.of(new NeedNote(1, NeedNote.Kind.WEEKDAY, "SAT", null, 3)));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), pool, f.draws());
        assertFalse(placed.conversations().isEmpty());
        for (FilledConversation c : placed.conversations()) {
            assertEquals(DayOfWeek.SATURDAY, startDay(f, c.messages().get(0), 0).plusDays(3).getDayOfWeek(),
                    c.messages().get(0).at().toString());
        }
    }

    @Test
    void aMixOfAnotherLanguageIsOnlyForAPersonaWhoMixesIt() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<PoolConversation> pool = many(f, other, 6, List.of()).stream().map(c -> presuming(c, Set.of(), "en", c.topics())).toList();
        assertTrue(placeWith(f, Leanings.NONE, f.styles(), pool, f.draws()).conversations().isEmpty());
        assertTrue(placeWith(f, leanings(PersonaProfile.Texting.MEDIUM, Set.of(), Set.of(), "de"), f.styles(), pool, f.draws()).conversations().isEmpty());
        assertFalse(placeWith(f, leanings(PersonaProfile.Texting.MEDIUM, Set.of(), Set.of(), "en"), f.styles(), pool, f.draws()).conversations().isEmpty());
    }

    @Test
    void aPersonaWithoutVoiceHasNoVoiceOfItsOwn() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<Annotation> notes = List.of(new EventNote(1, "v1", EventKind.MESSAGE, List.of(), 'A', null, 0, LocalTime.of(12, 0), null, Set.of()),
                new MediaNote(1, MediaNote.Kind.AUDIO, 'A', "v1"));
        List<PoolConversation> pool = manyWith(f, other, 6, List.of("[voice 0:12]", "tok", "tok"), notes);
        assertTrue(placeWith(f, Leanings.NONE, f.styles(), pool, f.draws()).conversations().isEmpty(), "a persona with no voice sent one");
        StyleBook speaks = new StyleBook(NEUTRAL.withVoiceRate(0.5), f.styles().personaTowards(), f.styles().contacts());
        assertFalse(placeWith(f, Leanings.NONE, speaks, pool, f.draws()).conversations().isEmpty(), "nothing was placed for a persona with voice");
    }

    @Test
    void anInterestMakesItsTopicMoreLikelyToBePlaced() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().stream().filter(p -> ConversationPlacer.weight(p.relation()) >= 2).findFirst().orElseThrow();
        List<PoolConversation> pool = new ArrayList<>();
        pool.add(presuming(conversation(f, "liked", other, 2, List.of()), Set.of(), "", List.of("music")));
        for (int i = 0; i < 9; i++) {
            pool.add(conversation(f, "plain-" + i, other, 2, List.of()));
        }
        int with = 0;
        int without = 0;
        for (int seed = 0; seed < 60; seed++) {
            Draws d = Draws.of(Seed.of(7, 100 + seed));
            with += placeWith(f, leanings(PersonaProfile.Texting.MEDIUM, Set.of("music"), Set.of(), null), f.styles(), pool, d)
                    .conversations().stream().anyMatch(c -> c.poolId().equals("liked")) ? 1 : 0;
            without += placeWith(f, Leanings.NONE, f.styles(), pool, d).conversations().stream().anyMatch(c -> c.poolId().equals("liked")) ? 1 : 0;
        }
        assertTrue(with > without, "the liked topic was placed " + with + " times with the interest and " + without + " without");
    }

    @Test
    void aContactOwedOneConversationHasNoReserve() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().stream().filter(p -> ConversationPlacer.weight(p.relation()) == 1).findFirst().orElseThrow();
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 12, List.of()), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        assertTrue(placed.reserve().isEmpty());
    }

    private static PoolConversation withSide(PoolConversation c, String id, int index, PoolSide side) {
        List<PoolSide> sides = new ArrayList<>(c.sides());
        sides.set(index, side);
        return new PoolConversation(id, c.situation(), c.language(), c.group(), sides, c.topics(), c.requires(), c.mix(), c.messages(), 2,
                c.annotations());
    }

    private static PoolConversation withMessages(PoolConversation c, String id, List<PoolMessage> messages) {
        return new PoolConversation(id, c.situation(), c.language(), c.group(), c.sides(), c.topics(), c.requires(), c.mix(), messages, 2,
                c.annotations());
    }

    @Test
    void aConversationIsPlacedOnlyForSidesThatFitThePersonaAndTheContact() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        PoolConversation fit = conversation(f, "fit", other, 2, List.of());
        PoolSide a = fit.sides().get(0);
        PoolSide b = fit.sides().get(1);
        Relation nobody = java.util.Arrays.stream(Relation.values())
                .filter(r -> f.world().people().stream().noneMatch(p -> p.relation() == r)).findFirst().orElseThrow();
        Gender otherGender = a.gender() == Gender.FEMALE ? Gender.MALE : Gender.FEMALE;
        List<PoolConversation> pool = new ArrayList<>(many(f, other, 6, List.of()));
        for (int i = 0; i < 6; i++) {
            pool.add(withSide(fit, "bad-relation-" + i, 1, new PoolSide('B', nobody, b.age(), b.gender(), b.register())));
            pool.add(withSide(fit, "bad-contact-age-" + i, 1, new PoolSide('B', b.relation(), new AgeBand(110, 110), b.gender(), b.register())));
            pool.add(withSide(fit, "bad-persona-age-" + i, 0, new PoolSide('A', null, new AgeBand(110, 110), a.gender(), a.register())));
            pool.add(withSide(fit, "bad-persona-gender-" + i, 0, new PoolSide('A', null, a.age(), otherGender, a.register())));
            pool.add(withSide(fit, "bad-contact-gender-" + i, 1, new PoolSide('B', b.relation(), b.age(), otherGender, b.register())));
            pool.add(withSide(fit, "bad-register-" + i, 1, new PoolSide('B', b.relation(), b.age(), b.gender(), Register.STREET)));
        }
        Map<String, PoolConversation> byId = new HashMap<>();
        pool.forEach(c -> byId.put(c.id(), c));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), pool, f.draws());
        assertTrue(placed.conversations().stream().anyMatch(c -> !c.poolId().startsWith("bad-")), "nothing fitting was placed");
        WorldPerson self = f.world().self();
        for (FilledConversation c : placed.conversations()) {
            WorldPerson contact = f.world().person(c.contactIds().get(0)).orElseThrow();
            PoolSide ps = byId.get(c.poolId()).sides().get(0);
            PoolSide cs = byId.get(c.poolId()).sides().get(1);
            String what = c.poolId() + " for " + contact.id();
            assertEquals(contact.relation(), cs.relation(), what);
            assertTrue(ps.age().contains(f.age(self)) && cs.age().contains(f.age(contact)), what);
            assertEquals(self.gender(), ps.gender(), what);
            assertEquals(contact.gender(), cs.gender(), what);
            assertTrue(Math.abs(ps.register().ordinal() - NEUTRAL.register().ordinal()) <= 1, what);
            assertTrue(Math.abs(cs.register().ordinal() - NEUTRAL.register().ordinal()) <= 1, what);
        }
    }

    @Test
    void noPoolConversationIsPlacedTwice() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().stream().filter(p -> ConversationPlacer.weight(p.relation()) >= 2).findFirst().orElseThrow();
        // three conversations for a contact who is owed more places than that: a repeat would fill the rest
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), many(f, other, 3, List.of()), f.draws());
        List<String> ids = new ArrayList<>();
        placed.conversations().forEach(c -> ids.add(c.poolId()));
        placed.reserve().forEach(c -> ids.add(c.poolId()));
        assertFalse(ids.isEmpty(), "nothing was placed, so nothing was checked");
        assertEquals(ids.size(), new java.util.HashSet<>(ids).size(), "a pool conversation twice: " + ids);
    }

    @Test
    void aSlotHasOneValueInAConversation() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Set<String> cafes = new java.util.HashSet<>();
        f.world().places().stream().filter(p -> p.kind() == org.oblivios.decoy.content.story.PlaceKind.CAFE).forEach(p -> cafes.add(p.name()));
        assertTrue(cafes.size() > 1, "the world has one cafe, so one value cannot be told from two");
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 12, List.of("tok {PLACE_CAFE}", "tok", "tok {PLACE_CAFE}"), List.of()), f.draws());
        assertFalse(placed.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        for (FilledConversation c : placed.conversations()) {
            assertEquals(c.messages().get(0).body(), c.messages().get(2).body(), c.poolId());
        }
    }

    @Test
    void aMessageOfThePersonaInASleepIsNotPlaced() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        PoolConversation base = conversation(f, "night", other, 2, List.of());
        // three in the night: the persona writes at 03:00, a sleep of any pattern
        List<PoolMessage> night = List.of(new PoolMessage(0, 180, 'A', "tok"), new PoolMessage(0, 185, 'B', "tok"), new PoolMessage(0, 190, 'A', "tok"));
        // the contact writes in the night, the persona by day: nothing of the persona's is asleep
        List<PoolMessage> theirs = List.of(new PoolMessage(0, 600, 'A', "tok"), new PoolMessage(1, 180, 'B', "tok"), new PoolMessage(1, 600, 'A', "tok"));
        List<PoolConversation> pool = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            pool.add(withMessages(base, "night-" + i, night));
            pool.add(withMessages(base, "theirs-" + i, theirs));
        }
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(), pool, f.draws());
        assertTrue(placed.conversations().stream().noneMatch(c -> c.poolId().startsWith("night-")), "a conversation of the persona in a sleep was placed");
        assertTrue(placed.conversations().stream().anyMatch(c -> c.poolId().startsWith("theirs-")), "the contact's night messages were refused too");
        for (FilledConversation c : placed.conversations()) {
            for (org.oblivios.decoy.content.surface.SmsMessage m : c.messages()) {
                assertFalse(!m.incoming() && f.frame().availability().asleepWithin(m.at(), java.time.Duration.ofMinutes(30)),
                        c.poolId() + " has a message of the persona in a sleep at " + m.at());
            }
        }
    }

    /** The written minute is not the time of the message: it gets a second inside it, and a correction may follow. */
    @Test
    void theMinuteAtTheEdgeOfASleepIsNoTimeToWrite() {
        Fixture f = fixture();
        // a sleep from 22:30 every night, so the edge T-ASLEEP judges by is 23:00:00 sharp
        List<org.oblivios.decoy.content.chronicle.Event> nights = new ArrayList<>();
        org.oblivios.decoy.content.chronicle.Event any = f.frame().events().stream()
                .filter(e -> e.kind() == org.oblivios.decoy.content.chronicle.EventKind.SLEEP).findFirst().orElseThrow();
        for (int d = -1; d <= 40; d++) {
            Instant from = f.today().minusDays(d).atTime(22, 30).atZone(f.zone()).toInstant();
            nights.add(new org.oblivios.decoy.content.chronicle.Event("night" + d, any.kind(), from, from.plusSeconds(8 * 3600),
                    f.zone(), any.placeId(), any.people(), any.layer(), any.traces(), any.details(), any.origin()));
        }
        nights.sort(java.util.Comparator.comparing(org.oblivios.decoy.content.chronicle.Event::start));
        Instant now = f.today().atTime(12, 0).atZone(f.zone()).toInstant();
        Chronicle chronicle = new Chronicle(nights, f.frame().routine(), List.of(), now.minus(java.time.Duration.ofDays(30)), now,
                f.zone());
        PoolConversation base = conversation(f, "edge", f.contacts().get(0), 2, List.of());
        PoolConversation atTheEdge = withMessages(base, "at-the-edge", List.of(new PoolMessage(0, 23 * 60, 'A', "tok")));
        PoolConversation before = withMessages(base, "before", List.of(new PoolMessage(0, 22 * 60 + 58, 'A', "tok")));
        Placed placed = ConversationPlacer.place(f.world(), chronicle, f.styles(), f.lang(), f.pack(), List.of(atTheEdge, before),
                f.draws());
        assertTrue(placed.conversations().stream().noneMatch(c -> c.poolId().equals("at-the-edge")), "written inside the sleep");
        assertTrue(placed.conversations().stream().anyMatch(c -> c.poolId().equals("before")), "two minutes before is awake");
    }

    /** Few candidate days, so that two draws of a start day meet: the Saturdays of one month. */
    private static final DayNote MARCH_SATURDAYS = new DayNote(1, Set.of(), Set.of(DayOfWeek.SATURDAY), Set.of(java.time.Month.MARCH));

    private static List<PoolConversation> manyFor(Fixture f, int contacts, int each, List<Annotation> notes) {
        List<PoolConversation> pool = new ArrayList<>();
        for (int c = 0; c < contacts; c++) {
            for (int i = 0; i < each; i++) {
                pool.add(conversation(f, "nl-c" + c + "-" + i, f.contacts().get(c), 2, notes));
            }
        }
        return pool;
    }

    @Test
    void noTwoConversationsTakeTheSameTimeOfThePersona() {
        Fixture f = fixture();
        EventNote meet = new EventNote(1, "e1", EventKind.MEETUP, List.of("B"), 'A', null, 1, LocalTime.of(12, 0), LocalTime.of(13, 0), Set.of());
        List<Event> events = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyFor(f, 6, 12, List.of(MARCH_SATURDAYS, meet)), f.draws()).events();
        assertTrue(events.size() > 3, "too few events to judge: " + events.size());
        for (int i = 0; i < events.size(); i++) {
            for (int j = i + 1; j < events.size(); j++) {
                assertFalse(events.get(i).start().isBefore(events.get(j).end()) && events.get(j).start().isBefore(events.get(i).end()),
                        events.get(i).id() + " and " + events.get(j).id() + " both take " + events.get(i).start());
            }
        }
    }

    @Test
    void twoConversationsOfOneThreadShareNoDay() {
        Fixture f = fixture();
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyFor(f, 1, 60, List.of(MARCH_SATURDAYS)), f.draws());
        assertTrue(placed.conversations().size() > 2, "too few conversations to judge: " + placed.conversations().size());
        List<LocalDate> days = new ArrayList<>();
        for (FilledConversation c : placed.conversations()) {
            c.messages().stream().map(m -> LocalDate.ofInstant(m.at(), f.zone())).distinct().forEach(days::add);
        }
        assertEquals(days.size(), new java.util.HashSet<>(days).size(), "two conversations of one thread on one day: " + days);
    }

    @Test
    void aMediumOfARoutineBlockIsNeverPlaced() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        EventNote work = new EventNote(1, "k1", EventKind.WORK, List.of("A"), 'A', null, 0, LocalTime.of(12, 30), null, Set.of());
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyWith(f, other, 12, List.of("tok [photo]", "tok", "tok"), List.of(new MediaNote(1, MediaNote.Kind.PHOTO, 'A', "k1"), work)),
                f.draws());
        for (FilledConversation c : placed.conversations()) {
            for (SmsMessage m : c.messages()) {
                assertTrue(m.mediaKey() == null || placed.events().stream().anyMatch(e -> e.id().equals(m.mediaKey())),
                        "no event " + m.mediaKey() + " holds the picture of " + c.poolId());
            }
        }
    }

    @Test
    void aVoiceOfTheOwnIsRefusedWhateverItsCase() {
        Fixture f = fixture();
        List<Annotation> notes = List.of(new EventNote(1, "v1", EventKind.MESSAGE, List.of(), 'A', null, 0, LocalTime.of(12, 0), null, Set.of()),
                new MediaNote(1, MediaNote.Kind.AUDIO, 'A', "v1"));
        List<PoolConversation> pool = manyWith(f, f.contacts().get(0), 6, List.of("[Voice 0:12]", "tok", "tok"), notes);
        assertTrue(placeWith(f, Leanings.NONE, f.styles(), pool, f.draws()).conversations().isEmpty(), "a persona with no voice sent one");
    }

    @Test
    void anEndBeforeTheStartIsOnTheNextDay() {
        ZoneId zone = ZoneId.of("Europe/Amsterdam");
        Instant from = LocalDate.of(2026, 3, 6).atTime(22, 0).atZone(zone).toInstant();
        assertEquals(LocalDate.of(2026, 3, 7).atTime(2, 0).atZone(zone).toInstant(), ConversationPlacer.eventEnd(LocalTime.of(2, 0), from, zone));
        assertEquals(LocalDate.of(2026, 3, 6).atTime(23, 30).atZone(zone).toInstant(),
                ConversationPlacer.eventEnd(LocalTime.of(23, 30), from, zone));
        assertEquals(from.plusSeconds(3600), ConversationPlacer.eventEnd(null, from, zone));
    }

    @Test
    void anAppointmentIsOnAWorkingDay() {
        Fixture f = fixture();
        EventNote visit = new EventNote(1, "a1", EventKind.APPOINTMENT, List.of("B"), 'A', null, 0, LocalTime.of(20, 0), LocalTime.of(20, 30),
                Set.of(Trace.PHOTO));
        List<Event> events = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), f.pack(),
                manyFor(f, 6, 40, List.of(visit)), f.draws()).events();
        assertTrue(events.size() > 5, "too few appointments to judge: " + events.size());
        Set<LocalDate> holidays = f.frame().events().stream().filter(e -> e.kind() == EventKind.PUBLIC_HOLIDAY)
                .map(e -> LocalDate.ofInstant(e.start(), f.zone())).collect(java.util.stream.Collectors.toSet());
        for (Event e : events) {
            LocalDate day = LocalDate.ofInstant(e.start(), f.zone());
            assertTrue(day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY && !holidays.contains(day),
                    "an appointment on " + day + ", a " + day.getDayOfWeek());
        }
    }

    /** A minute that is full spills into the next: a burst before midnight would run past a phone read just after it. */
    @Test
    void aBurstNeverRunsPastNow() {
        Fixture f = fixture();
        Instant now = f.today().atTime(0, 0, 10).atZone(f.zone()).toInstant();
        Chronicle shortPhone = new Chronicle(f.frame().events(), f.frame().routine(), f.frame().trips(),
                now.minus(java.time.Duration.ofDays(2)), now, f.zone());
        WorldPerson other = f.contacts().get(0);
        PoolConversation base = conversation(f, "burst", other, 2, List.of());
        List<PoolMessage> burst = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            burst.add(new PoolMessage(0, 23 * 60 + 59, 'B', "tok"));
        }
        Placed placed = ConversationPlacer.place(f.world(), shortPhone, f.styles(), f.lang(), f.pack(),
                List.of(withMessages(base, "late", burst)), f.draws());
        for (FilledConversation c : placed.conversations()) {
            for (SmsMessage m : c.messages()) {
                assertTrue(m.at().isBefore(now), "a message at " + m.at() + " of a phone read at " + now);
            }
        }
        // the same burst a day earlier in the day is placed, so the conversation itself is not what is refused
        Instant noon = f.today().atTime(12, 0).atZone(f.zone()).toInstant();
        Chronicle later = new Chronicle(f.frame().events(), f.frame().routine(), f.frame().trips(),
                noon.minus(java.time.Duration.ofDays(2)), noon, f.zone());
        assertFalse(ConversationPlacer.place(f.world(), later, f.styles(), f.lang(), f.pack(),
                List.of(withMessages(base, "late", burst)), f.draws()).conversations().isEmpty());
    }

    @Test
    void theOrderOfThePoolChangesNothing() {
        Fixture a = fixture();
        Fixture b = fixture();
        List<PoolConversation> pool = manyFor(a, 3, 12, List.of());
        List<PoolConversation> turned = new ArrayList<>(manyFor(b, 3, 12, List.of()));
        java.util.Collections.reverse(turned);
        assertEquals(ConversationPlacer.place(a.world(), a.frame(), a.styles(), a.lang(), a.pack(), pool, a.draws()).conversations(),
                ConversationPlacer.place(b.world(), b.frame(), b.styles(), b.lang(), b.pack(), turned, b.draws()).conversations());
    }

    @Test
    void sameSeedSamePlacement() {
        Fixture a = fixture();
        Fixture b = fixture();
        WorldPerson otherA = a.contacts().get(0);
        WorldPerson otherB = b.contacts().get(0);
        assertEquals(ConversationPlacer.place(a.world(), a.frame(), a.styles(), a.lang(), a.pack(), many(a, otherA, 12, List.of()), a.draws()),
                ConversationPlacer.place(b.world(), b.frame(), b.styles(), b.lang(), b.pack(), many(b, otherB, 12, List.of()), b.draws()));
    }
}
