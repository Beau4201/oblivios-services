// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldBuilder;
import org.oblivios.decoy.content.world.WorldPerson;

class ConversationPlacerTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final StyleVector NEUTRAL = new StyleVector(Register.NEUTRAL, Caps.STANDARD, Punctuation.FULL, 0, 1, Length.MEDIUM, 0, 0);

    /** One world and its frame chronicle: an office worker of Utrecht on Monday to Friday, nine to five. */
    private record Fixture(World world, Chronicle frame, DataSet data, Draws draws, StyleBook styles, LanguagePack lang) {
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
        PersonaInputs in = Profiles.inputs();
        PersonaInputs at = new PersonaInputs(in.givenName(), in.familyName(), "utrecht", in.countryCode(), in.zone(), in.locale());
        WorkPattern hours = new WorkPattern(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), LocalTime.of(9, 0), LocalTime.of(17, 0), false);
        PersonaProfile profile = PersonaProfile.builder(at).birthYear(1988).gender(Gender.FEMALE).languages(List.of("nl"))
                .transport(Transport.BIKE).children(List.of()).activities(List.of()).job(JobKind.OFFICE).work(hours).build();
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
        Map<Relation, StyleVector> towards = new HashMap<>();
        for (Relation r : Relation.values()) {
            towards.put(r, NEUTRAL);
        }
        Map<String, StyleVector> theirs = new HashMap<>();
        world.people().forEach(p -> theirs.put(p.id(), NEUTRAL));
        return new Fixture(world, frame, data, draws, new StyleBook(NEUTRAL, towards, theirs), LanguagePack.of("nl"));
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
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(),
                List.of(conversation(f, "nl-p-1", other, 1, List.of())), f.draws());
        assertTrue(placed.conversations().isEmpty(), "a format 1 conversation was placed");
    }

    @Test
    void startDayFitsTheDayNotes() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        List<Annotation> notes = List.of(new DayNote(1, Set.of(DayKind.WEEKEND), Set.of(), Set.of()));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), many(f, other, 12, notes), f.draws());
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
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), many(f, other, 12, List.of(meet)), f.draws());
        assertFalse(placed.events().isEmpty(), "no event was placed, so nothing was checked");
        for (Event e : placed.events()) {
            assertTrue(f.frame().availability().free(e.start(), e.end()), "the persona is busy during " + e.start() + " to " + e.end());
        }
    }

    @Test
    void clockTimesStayAsWritten() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        Map<String, PoolConversation> pool = new HashMap<>();
        many(f, other, 6, List.of()).forEach(c -> pool.put(c.id(), c));
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), List.copyOf(pool.values()), f.draws());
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

    @Test
    void eventsOfConversationsEnterTheChronicle() {
        Fixture f = fixture();
        WorldPerson other = f.contacts().get(0);
        EventNote meet = new EventNote(1, "e1", EventKind.MEETUP, List.of("B"), 'A', null, 1, LocalTime.of(12, 0), LocalTime.of(13, 0), Set.of());
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), many(f, other, 6, List.of(meet)), f.draws());
        assertFalse(placed.events().isEmpty());
        Chronicle whole = ChronicleBuilder.complete(f.frame(), placed.events(), f.world(), f.data(), f.draws());
        for (Event e : placed.events()) {
            assertEquals(Event.Layer.CONVERSATION, e.layer());
            assertEquals(EventKind.MEETUP, e.kind());
            assertEquals(List.of(other.id()), e.people());
            assertTrue(whole.event(e.id()).isPresent(), "the chronicle lacks " + e.id());
        }
    }

    @Test
    void unfilledPlacesAreReported() {
        Fixture f = fixture();
        Placed placed = ConversationPlacer.place(f.world(), f.frame(), f.styles(), f.lang(), List.of(), f.draws());
        assertTrue(placed.conversations().isEmpty());
        assertEquals(f.contacts().size(), placed.unfilled().size(), "one entry per contact that is owed conversations");
        for (WorldPerson p : f.contacts()) {
            assertTrue(placed.unfilled().stream().anyMatch(u -> u.startsWith(p.id() + " ")), p.id() + " is not reported");
        }
    }
}
