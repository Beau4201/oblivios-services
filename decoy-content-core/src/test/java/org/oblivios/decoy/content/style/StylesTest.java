// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.style.StyleVector.Caps;
import org.oblivios.decoy.content.style.StyleVector.Length;
import org.oblivios.decoy.content.style.StyleVector.Punctuation;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.surface.Relation;

class StylesTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final int YEAR = 2026;

    private record Setup(Persona persona, World world, StyleBook book) {}

    /** The people the persona can write with: the ones with a phone. */
    private static List<WorldPerson> persons(Setup s) {
        return s.world().people().stream().filter(w -> w.phone() != null).toList();
    }

    private static Setup setup(long n, UnaryOperator<PersonaProfile.Builder> f) {
        PersonaInputs in = new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZoneId.of("Europe/Amsterdam"), Locale.forLanguageTag("nl-NL"));
        Persona p = org.oblivios.decoy.content.TestSetup.derive(Seed.of(n, 1), f.apply(PersonaProfile.builder(in)).build(), YEAR);
        List<MonthCount> months = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            months.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(11 - i), 60, 10, 8, 1_000_000L));
        }
        CountryPack nl = Packs.load("NL").orElseThrow();
        org.oblivios.decoy.content.TestSetup.Told told = org.oblivios.decoy.content.TestSetup.tell(p,
                VolumeModel.fromCounts(new VolumeCounts(months), org.oblivios.decoy.content.Draws.of(Seed.of(n, 2))), nl, NOW, org.oblivios.decoy.content.Draws.of(Seed.of(n, 3)),
                org.oblivios.decoy.content.Draws.of(Seed.of(n, 4)));
        return new Setup(p, told.world(), Styles.book(p, told.world(), org.oblivios.decoy.content.Draws.of(Seed.of(n, 5))));
    }

    private static StyleVector style(Register r) {
        return new StyleVector(r, Caps.LOWER, Punctuation.LIGHT, 0.2, 2, Length.SHORT, 0.03, 0.1);
    }

    @Test
    void chosenPersonaStyleIsKept() {
        StyleVector chosen = style(Register.FORMAL);
        assertEquals(chosen, setup(1, b -> b.style(chosen).voiceNotes(true)).book().persona());
    }

    @Test
    void whatNoRoundPicksComesFromTheAgeBand() {
        StyleVector open = setup(1, b -> b.voiceNotes(true)).persona().style();
        StylePicks street = new StylePicks(Register.STREET, null, null, null, null, null, null, null);
        assertEquals(open.withRegister(Register.STREET),
                setup(1, b -> b.style(street).voiceNotes(true)).book().persona());
    }

    @Test
    void noVoiceWhenThePersonaSendsNone() {
        assertEquals(0.0, setup(1, b -> b.style(style(Register.CASUAL)).voiceNotes(false)).book().persona().voiceRate());
    }

    @Test
    void personaWritesMoreFormallyToParentsThanToFriends() {
        for (Register r : List.of(Register.NEUTRAL, Register.CASUAL, Register.STREET)) {
            Setup s = setup(2, b -> b.style(style(r)));
            Register parent = towards(s, Relation.PARENT);
            Register friend = towards(s, Relation.FRIEND);
            assertTrue(parent.ordinal() < friend.ordinal(), r.name());
        }
    }

    /** The register the persona writes in to the first contact of the relation. */
    private static Register towards(Setup s, Relation r) {
        WorldPerson c = persons(s).stream().filter(x -> x.relation() == r).findFirst()
                .orElseThrow(() -> new AssertionError("the setup has no contact that is a " + r));
        return s.book().personaTowards().get(c.id()).register();
    }

    @Test
    void streetRegisterNeverTowardsAParent() {
        Setup s = setup(3, b -> b.style(style(Register.STREET)));
        boolean seen = false;
        for (WorldPerson c : persons(s)) {
            if (List.of(Relation.PARENT, Relation.STEP_PARENT, Relation.GRANDPARENT, Relation.IN_LAW, Relation.COLLEAGUE,
                    Relation.MANAGER, Relation.TEACHER, Relation.LANDLORD).contains(c.relation())) {
                assertNotEquals(Register.STREET, s.book().personaTowards().get(c.id()).register(), c.relation().name());
                seen = true;
            }
        }
        assertTrue(seen);
        assertEquals(Register.STREET, towards(s, Relation.FRIEND));
    }

    @Test
    void friendsStayWithinOneRegisterStepOfThePersona() {
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n, b -> b.style(style(Register.CASUAL)));
            for (WorldPerson c : persons(s)) {
                if (c.relation() == Relation.FRIEND || c.relation() == Relation.BEST_FRIEND || c.relation() == Relation.OLD_FRIEND) {
                    int d = s.book().contacts().get(c.id()).register().ordinal() - Register.CASUAL.ordinal();
                    assertTrue(Math.abs(d) <= 1, "friend register " + s.book().contacts().get(c.id()).register());
                }
            }
        }
    }

    @Test
    void streetFriendsOnlyForAStreetPersona() {
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n, b -> b.style(style(Register.CASUAL)));
            s.book().contacts().values().forEach(v -> assertNotEquals(Register.STREET, v.register()));
        }
    }

    @Test
    void colleaguesAreNeutralOrFormal() {
        boolean seen = false;
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n, b -> b.birthYear(YEAR - 30).job(PersonaProfile.JobKind.OFFICE));
            for (WorldPerson c : persons(s)) {
                if (c.relation() == Relation.COLLEAGUE) {
                    Register r = s.book().contacts().get(c.id()).register();
                    assertTrue(r == Register.NEUTRAL || r == Register.FORMAL, r.name());
                    seen = true;
                }
            }
        }
        assertTrue(seen);
    }

    @Test
    void contactOver55WritesStandardCapitalsAndFullPunctuation() {
        boolean seen = false;
        for (long n = 0; n < 5; n++) {
            Setup s = setup(n, b -> b);
            for (WorldPerson c : persons(s)) {
                if (YEAR - c.birthDate().getYear() >= 55) {
                    StyleVector v = s.book().contacts().get(c.id());
                    assertEquals(Caps.STANDARD, v.caps());
                    assertEquals(Punctuation.FULL, v.punctuation());
                    seen = true;
                }
            }
        }
        assertTrue(seen);
    }

    @Test
    void eachPersonHasOneStyle() {
        Setup s = setup(6, b -> b);
        Set<String> ids = new HashSet<>();
        persons(s).forEach(c -> ids.add(c.id()));
        assertEquals(ids, s.book().contacts().keySet(), "a contact has no style of its own, or a style has no contact");
        assertEquals(ids, s.book().personaTowards().keySet(), "the persona has no one style towards each contact");
    }

    @Test
    void aPairSharesItsEmoji() {
        Setup s = setup(4, b -> b);
        for (WorldPerson c : persons(s)) {
            double expected = (s.book().persona().emojiRate() + s.book().contacts().get(c.id()).emojiRate()) / 2;
            assertEquals(expected, s.book().personaTowards().get(c.id()).emojiRate(), 1e-9, c.id());
        }
    }

    /** The value of a field of a band in the data of the language. */
    private static double data(LanguagePack lang, String band, String field) {
        return Double.parseDouble(lang.text("style.band." + band + "." + field));
    }

    @Test
    void bandValuesFollowTheMeasuredChats() {
        LanguagePack lang = LanguagePack.of("nl");
        int writers = 8000;
        for (String band : lang.list("style.bands")) {
            String[] range = band.split("-");
            int age = (Integer.parseInt(range[0]) + Integer.parseInt(range[1])) / 2;
            var r = org.oblivios.decoy.content.Draws.of(Seed.of(1, 1)).stream("band." + band);
            int lower = 0;
            int none = 0;
            int full = 0;
            int shortLength = 0;
            double emoji = 0;
            double typo = 0;
            double burst = 0;
            for (int i = 0; i < writers; i++) {
                StyleVector v = Styles.ageBand(age, lang, r);
                lower += v.caps() == Caps.LOWER ? 1 : 0;
                none += v.punctuation() == Punctuation.NONE ? 1 : 0;
                full += v.punctuation() == Punctuation.FULL ? 1 : 0;
                shortLength += v.length() == Length.SHORT ? 1 : 0;
                emoji += v.emojiRate();
                typo += v.typoRate();
                burst += v.burst();
            }
            assertEquals(data(lang, band, "lower"), (double) lower / writers, 0.02, band + " lower case");
            assertEquals(data(lang, band, "punct-none"), (double) none / writers, 0.02, band + " no end mark");
            assertEquals(data(lang, band, "punct-full"), (double) full / writers, 0.02, band + " full stop");
            assertEquals(data(lang, band, "short"), (double) shortLength / writers, 0.02, band + " short messages");
            assertEquals(data(lang, band, "emoji"), emoji / writers, 0.01, band + " emoji");
            assertEquals(data(lang, band, "typo"), typo / writers, 0.005, band + " slips");
            double expectedBurst = 0;
            for (int n = 1; n <= 4; n++) {
                expectedBurst += n * data(lang, band, "burst-" + n);
            }
            assertEquals(expectedBurst, burst / writers, 0.05, band + " messages per turn");
        }
    }

    @Test
    void aWriterNeverComesOutOfTheStreetBand() {
        LanguagePack lang = LanguagePack.of("nl");
        var r = org.oblivios.decoy.content.Draws.of(Seed.of(1, 2)).stream("band");
        for (int age : List.of(11, 20, 40, 70)) {
            for (int i = 0; i < 2000; i++) {
                assertNotEquals(Register.STREET, Styles.ageBand(age, lang, r).register());
            }
        }
    }

    @Test
    void stepIsBounded() {
        assertEquals(Register.FORMAL, Styles.step(Register.NEUTRAL, -5));
        assertEquals(Register.STREET, Styles.step(Register.CASUAL, 5));
        assertEquals(Register.NEUTRAL, Styles.step(Register.CASUAL, -1));
    }

    @Test
    void sameSeedSameBook() {
        assertEquals(setup(7, b -> b).book(), setup(7, b -> b).book());
    }
}
