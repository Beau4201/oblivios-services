// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.style.StyleVector.Caps;
import org.oblivios.decoy.content.style.StyleVector.Length;
import org.oblivios.decoy.content.style.StyleVector.Punctuation;
import org.oblivios.decoy.content.style.StyleVector.Register;

class StyleRoundsTest {
    private static final StyleVector BAND = new StyleVector(Register.FORMAL, Caps.MIXED, Punctuation.LIGHT, 0.13, 2,
            Length.MEDIUM, 0.06, 0.08);

    @Test
    void aLanguageWithRoundsHasFourOfThreeChats() {
        List<StyleRounds.Round> rounds = StyleRounds.of("nl-NL");
        assertEquals(4, rounds.size());
        for (StyleRounds.Round round : rounds) {
            assertEquals(3, round.options().size());
            round.options().forEach(o -> assertTrue(o.messages().stream().noneMatch(String::isBlank)));
        }
        assertEquals("Zie ik je om 3 uur?", rounds.get(0).incoming());
        assertNull(rounds.get(1).incoming());
        assertEquals(3, rounds.get(2).options().get(2).messages().size());
    }

    @Test
    void aLanguageWithoutRoundsHasNone() {
        assertTrue(StyleRounds.of("en").isEmpty());
    }

    @Test
    void picksSetTheirValuesAndLeaveTheRestToTheBand() {
        List<StyleRounds.Round> rounds = StyleRounds.of("nl");
        StylePicks picks = StylePicks.NONE
                .and(rounds.get(0).options().get(2).picks())
                .and(rounds.get(1).options().get(2).picks())
                .and(rounds.get(2).options().get(2).picks())
                .and(rounds.get(3).options().get(0).picks());
        assertEquals(new StyleVector(Register.STREET, Caps.LOWER, Punctuation.NONE, 0, 3, Length.SHORT, 0.06, 0.08),
                picks.on(BAND));
        assertEquals(BAND, StylePicks.NONE.on(BAND));
        assertEquals(BAND, StylePicks.of(BAND).on(BAND.withRegister(Register.STREET)));
    }
}
