// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.pool.gate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class WordsTest {

    /** A slot is written in capitals: it has to go before the text is lower-cased, or {NAME_A} becomes the words "name" and "a" (DECOY-R6). */
    @Test
    void aSlotAndAMarkerAreNoWordsInTheFoldedText() {
        assertEquals(List.of("hi", "dont", "ok"), Words.folded(List.of("Hi {NAME_A} don't OK [voice 0:12]")));
    }
}
