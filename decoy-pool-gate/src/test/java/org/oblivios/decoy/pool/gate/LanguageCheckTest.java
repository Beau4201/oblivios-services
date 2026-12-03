// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.pool.gate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.lang.LanguagePack;

class LanguageCheckTest {
    /** The words of a text lose their apostrophes, so the stop words must lose theirs to be met. */
    @Test
    void aStopWordWithAnApostropheIsMet() {
        List<String> written = LanguagePack.of("en").list("stopwords").stream().filter(w -> w.contains("'") || w.contains("’")).toList();
        assertEquals(false, written.isEmpty(), "no stop word has an apostrophe, so nothing was checked");
        assertEquals(1.0, LanguageCheck.share(Words.folded(written), "en"));
    }
}
