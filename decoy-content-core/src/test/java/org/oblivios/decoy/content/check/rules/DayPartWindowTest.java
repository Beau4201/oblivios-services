// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.lang.LanguagePack;

/**
 * The window a language adds to a part of the day (ruling 166). No English persona can be built (the data has no
 * English country pack), so the rule's decision is tested on the language data it reads.
 */
class DayPartWindowTest {
    private static final LanguagePack EN = LanguagePack.of("en");
    private static final LanguagePack NL = LanguagePack.of("nl");

    private static int minute(int hour, int min) {
        return hour * 60 + min;
    }

    @Test
    void englishNightMayBeSaidUntilSixInTheMorning() {
        assertTrue(TDayPart.inside(EN, "NIGHT", minute(2, 0)));
        assertTrue(TDayPart.inside(EN, "NIGHT", minute(22, 0)));
        assertFalse(TDayPart.inside(EN, "NIGHT", minute(6, 0)));
        assertFalse(TDayPart.inside(EN, "NIGHT", minute(14, 0)));
    }

    @Test
    void englishEveningMayBeSaidUntilHalfPastEleven() {
        assertTrue(TDayPart.inside(EN, "EVENING", minute(19, 0)));
        assertTrue(TDayPart.inside(EN, "EVENING", minute(22, 0)));
        assertTrue(TDayPart.inside(EN, "EVENING", minute(23, 29)));
        assertFalse(TDayPart.inside(EN, "EVENING", minute(23, 30)));
        assertFalse(TDayPart.inside(EN, "EVENING", minute(17, 59)));
    }

    @Test
    void aLanguageWithoutAWindowKeepsItsPartAsCldrWritesIt() {
        for (String part : List.of("MORNING", "AFTERNOON", "EVENING", "NIGHT")) {
            assertFalse(NL.has("daypart." + part + ".also.from"), part);
        }
        assertTrue(TDayPart.inside(NL, "NIGHT", minute(1, 0)));
        assertFalse(TDayPart.inside(NL, "NIGHT", minute(6, 0)));
        assertTrue(TDayPart.inside(NL, "EVENING", minute(23, 59)));
        assertFalse(TDayPart.inside(NL, "EVENING", minute(17, 59)));
    }

    @Test
    void theWindowIsPartOfTheLanguageDataAndNamesItsSource() {
        assertEquals("0", EN.text("daypart.NIGHT.also.from"));
        assertEquals("360", EN.text("daypart.NIGHT.also.until"));
        assertEquals("1260", EN.text("daypart.EVENING.also.from"));
        assertEquals("1410", EN.text("daypart.EVENING.also.until"));
    }
}
