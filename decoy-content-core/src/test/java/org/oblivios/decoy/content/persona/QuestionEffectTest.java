// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.persona;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.lang.reflect.RecordComponent;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.harness.HarnessTest;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.plan.ContentPlan;

/** Every setup question visibly shapes the decoy (design, goals): a question that changes nothing is removed. */
class QuestionEffectTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);

    /**
     * Per question the {@link PhoneViews} components it drives, from the setup table of the design. Empty until the view
     * tasks convert their views; each adds its rows. A row the test shows false is a finding, never deleted to pass.
     */
    private static final Map<Question, Set<String>> DRIVES = Map.ofEntries(Map.entry(Question.GENDER, Set.of("people")),
            Map.entry(Question.BIRTH_YEAR, Set.of("people")), Map.entry(Question.PARENTS, Set.of("people")),
            Map.entry(Question.SIBLINGS, Set.of("people")), Map.entry(Question.CIRCLE, Set.of("people")),
            Map.entry(Question.TRIPS, Set.of("media", "calendar", "mail")), Map.entry(Question.JOB, Set.of("people", "calendar")),
            Map.entry(Question.WORK_PATTERN, Set.of("people", "calendar")), Map.entry(Question.TEXTING, Set.of("people")),
            Map.entry(Question.STYLE, Set.of("people")), Map.entry(Question.VOICE_NOTES, Set.of("people")),
            Map.entry(Question.CHILDREN, Set.of("calendar", "media", "people")), Map.entry(Question.PETS, Set.of("calendar", "media")),
            Map.entry(Question.GIVEN_NAME, Set.of("people", "mail")), Map.entry(Question.FAMILY_NAME, Set.of("people")),
            Map.entry(Question.TRANSPORT, Set.of("calendar", "network")),
            Map.entry(Question.CITY, Set.of("network")), Map.entry(Question.OPERATOR, Set.of("browser", "network", "people")),
            Map.entry(Question.BANK, Set.of("browser")), Map.entry(Question.SUPERMARKET, Set.of("browser", "usage")), Map.entry(Question.ACTIVITIES, Set.of("calendar", "media")),
            Map.entry(Question.INTERESTS, Set.of("browser", "media")), Map.entry(Question.LANGUAGES, Set.of("device")),
            Map.entry(Question.FRIEND_GROUPS, Set.of("people")), Map.entry(Question.RELATIONSHIP, Set.of("people")),
            Map.entry(Question.PARTNER_AT_HOME, Set.of("people")), Map.entry(Question.HOUSEHOLD, Set.of("people")));
    // MIX_LANGUAGE and STYLE do not drive the device (ruling 147 (e)): the mix lives in the words of the pool's conversations, and a
    // style changes the learned words only where the persona types a short word three times, which the test pool does not.
    // HOLIDAYS does not drive the calendar yet (ruling 141 (h)): the kept holidays have dates and no name in any language.
    // PETS does not drive the people: no contact depends on a pet, and a pet reaches a thread only through a pool
    // conversation that has its slot, which the test pool does not hold.

    /**
     * The questions whose other answer changes no view of seed 9, each with why. The test fails when a question is silent and
     * not listed, and when a listed one drives a view: an exception is deleted the day it stops being true.
     */
    private static final Map<Question, String> SILENT_BY_DESIGN = Map.of(
            Question.NATIONALITY, "drives Fact.EXPAT (Persona.isExpat); the full test profile is an expat already through MIX_LANGUAGE",
            Question.MIX_LANGUAGE, "steers the pool's choice and L-LANGUAGE; the test pool holds no conversation with a mix (ruling 147 (e))",
            Question.BACKGROUND, "names exist for NL only, so another answer is refused (NameData.backgrounds)",
            Question.PARENTS_TOGETHER, "read by Circle (a draw) and WorldBuilder; the other answer changes no view in seed 9",
            Question.HOLIDAYS, "shapes the chronicle only; no view shows a holiday name (ruling 141 (h))");

    private static Persona derive(PersonaProfile p) {
        PersonaInputs in = p.inputs();
        CountryPack pack = Packs.forDevice(in.countryCode(), in.zone(), in.locale()).pack();
        return Persona.derive(Draws.of(Seed.of(9, 9)), p, TODAY, pack, DataSet.of(pack.code()));
    }

    @Test
    void everyQuestionHasAnAlternative() {
        for (Question changed : Question.values()) {
            PersonaProfile alternative = Profiles.alternative(changed);
            for (Question q : Question.values()) {
                Object before = Profiles.answer(Profiles.full(), q);
                Object after = Profiles.answer(alternative, q);
                if (q == changed) {
                    assertNotEquals(before, after, changed + " has no other answer");
                } else {
                    assertEquals(before, after, changed + " also changes " + q);
                }
            }
        }
    }

    @Test
    void everyAnswerHasAQuestion() {
        // the six values of the inputs hold three questions; the country, zone and locale are read from the device
        assertEquals(PersonaProfile.class.getRecordComponents().length - 1 + 3, Question.values().length);
        for (Question q : Question.values()) {
            assertEquals(true, q.screen() >= 2 && q.screen() <= 6, q + " is on screen " + q.screen());
        }
    }

    @Test
    void everyQuestionChangesThePersona() {
        Persona full = derive(Profiles.full());
        for (Question q : Question.values()) {
            assertNotEquals(full, derive(Profiles.alternative(q)), q + " changes nothing");
        }
    }

    /** The calendar view reads the routine only once it is a view of the chronicle; until then the chronicle shows it. */
    @Test
    void theRoutineAnswersShapeTheChronicle() {
        for (Question q : new Question[] {Question.WORK_PATTERN, Question.ACTIVITIES}) {
            assertNotEquals(PlanHarness.plan(Profiles.full(), Seed.of(9, 9)).chronicle().events(),
                    PlanHarness.plan(Profiles.alternative(q), Seed.of(9, 9)).chronicle().events(), q + " changes no event");
        }
    }

    @Test
    void everyQuestionDrivesItsViews() throws ReflectiveOperationException {
        for (Map.Entry<Question, Set<String>> row : DRIVES.entrySet()) {
            ContentPlan before = PlanHarness.plan(Profiles.full(), Seed.of(9, 9));
            ContentPlan after = PlanHarness.plan(Profiles.alternative(row.getKey()), Seed.of(9, 9));
            if (row.getKey() == Question.PETS) {
                // the calendar names a pet in the alarm of a working day, in a run and in a note; with children the alarm
                // is for bringing them, which no pet is part of, so the pet is changed in a profile without children
                before = PlanHarness.plan(Profiles.fullBuilder(Profiles.inputs()).children(java.util.List.of()).build(), Seed.of(9, 9));
                after = PlanHarness.plan(Profiles.fullBuilder(Profiles.inputs()).children(java.util.List.of())
                        .pets(java.util.List.of(new PetAnswer(PersonaProfile.Pet.CAT, "Pip"))).build(), Seed.of(9, 9));
            }
            for (String view : row.getValue()) {
                assertNotEquals(component(PhoneViews.of(before), view), component(PhoneViews.of(after), view),
                        row.getKey() + " does not drive " + view);
            }
            for (ContentPlan p : new ContentPlan[] {before, after}) {
                assertEquals(java.util.List.of(),
                        Checks.all(p).stream().filter(v -> HarnessTest.MUST_PASS.contains(v.ruleId())).toList(), row.getKey().name());
            }
        }
    }

    /**
     * A question whose other answer changes no view of the phone is removed from the setup (design, goals). Measured over every
     * question, not over {@link #DRIVES}: the failure names every silent question at once.
     */
    @Test
    void noQuestionDrivesNothing() throws ReflectiveOperationException {
        PhoneViews before = PhoneViews.of(PlanHarness.plan(Profiles.full(), Seed.of(9, 9)));
        java.util.Set<Question> silent = java.util.EnumSet.noneOf(Question.class);
        for (Question q : Question.values()) {
            PhoneViews after;
            try {
                after = PhoneViews.of(PlanHarness.plan(Profiles.alternative(q), Seed.of(9, 9)));
            } catch (IllegalArgumentException refused) {
                silent.add(q);
                continue;
            }
            boolean changes = false;
            for (RecordComponent c : PhoneViews.class.getRecordComponents()) {
                changes |= !java.util.Objects.equals(component(before, c.getName()), component(after, c.getName()));
            }
            if (!changes) {
                silent.add(q);
            }
        }
        assertEquals(SILENT_BY_DESIGN.keySet(), silent, "questions that change no view, against the ones that may");
    }

    private static Object component(PhoneViews v, String name) throws ReflectiveOperationException {
        for (RecordComponent c : PhoneViews.class.getRecordComponents()) {
            if (c.getName().equals(name)) {
                return c.getAccessor().invoke(v);
            }
        }
        throw new IllegalArgumentException("PhoneViews has no component " + name);
    }
}
