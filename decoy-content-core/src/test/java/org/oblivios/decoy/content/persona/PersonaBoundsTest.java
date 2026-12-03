// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.persona;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.persona.PersonaProfile.Housing;
import org.oblivios.decoy.content.persona.PersonaProfile.JobKind;

class PersonaBoundsTest {
    private static PersonaProfile.Builder born(int year) {
        return PersonaProfile.builder(Profiles.inputs()).birthYear(year);
    }

    private static Persona persona(long n, PersonaProfile.Builder b) {
        return TestSetup.derive(Seed.of(n, 9), b.build(), 2026);
    }

    private static String refusal(PersonaProfile.Builder b) {
        return assertThrows(IllegalArgumentException.class, () -> persona(1, b)).getMessage();
    }

    /** A parent is 25 years older or more and at most 100, so from 76 on none can be alive. */
    @Test
    void aPersonaTooOldForALivingParentHasNone() {
        for (long n = 0; n < 200; n++) {
            Persona p = persona(n, born(1946));
            assertFalse(p.parentsAlive(), "a living parent of a persona of 80, seed " + n);
            assertTrue(p.housing() != Housing.WITH_PARENTS);
        }
        assertTrue(refusal(born(1946).parents(List.of(new ParentAnswer(Gender.FEMALE, true, null)))).startsWith("parents: "));
        assertTrue(refusal(born(1946).housing(Housing.WITH_PARENTS)).startsWith("parents: "));
        assertTrue(persona(1, born(1951).parents(List.of(new ParentAnswer(Gender.FEMALE, true, null)))).parentsAlive());
    }

    @Test
    void aSiblingIsNoOlderThanAPersonCanBe() {
        assertTrue(refusal(born(1990).siblings(List.of(new SiblingAnswer(101, Gender.MALE, null)))).startsWith("siblings: "));
        assertEquals(100, persona(1, born(1990).siblings(List.of(new SiblingAnswer(100, Gender.MALE, null)))).siblings().get(0).age());
    }

    /** Schooling is compulsory below 18: no full work pattern is drawn, and a given pattern makes no office worker. */
    @Test
    void aMinorIsAPupilUnlessTheAnswerSaysAnotherJob() {
        for (long n = 0; n < 300; n++) {
            assertEquals(JobKind.PUPIL, persona(n, born(2009)).job(), "seed " + n);
        }
        WorkPattern hours = new WorkPattern(Set.of(DayOfWeek.MONDAY), LocalTime.of(9, 0), LocalTime.of(17, 0), false);
        assertEquals(JobKind.PUPIL, persona(1, born(2009).work(hours)).job());
        assertEquals(JobKind.SHIFT, persona(1, born(2009).job(JobKind.SHIFT)).job());
    }
}
