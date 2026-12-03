// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.country;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;
import org.junit.jupiter.api.Test;

class HolidayRuleTest {

    /** The key is looked up in language files with ASCII keys: a device whose digits are not ASCII must not change it (DECOY-R1). */
    @Test
    void theKeyIsAsciiWhateverTheDefaultLocale() {
        Locale before = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG-u-nu-arab"));
        try {
            assertEquals("holiday.03-07", HolidayRule.parse("fixed 03-07").key());
            assertEquals("holiday.12-25", HolidayRule.parse("fixed-sunday-back 12-25").key());
            assertEquals("holiday.easter.1", HolidayRule.parse("easter 1").key());
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, before);
        }
    }
}
