// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.lang;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class LanguagePackTest {
    private static final Pattern SLOT = Pattern.compile("\\{([^}]*)}");
    private static final Set<String> SLOTS = Set.of("name", "place", "day", "time", "n", "code", "ref", "customer");

    private static Properties raw(String tag) throws IOException {
        try (InputStream in = LanguagePack.class.getResourceAsStream("/org/oblivios/decoy/content/data/lang/" + tag + ".properties")) {
            Properties p = new Properties();
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return p;
        }
    }

    @Test
    void languageWithoutDataIsRefused() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> LanguagePack.of("de"));
        assertEquals("no language data for de", e.getMessage());
    }

    @Test
    void availableLanguagesAreRead() {
        assertEquals(Set.of("en", "nl"), LanguagePack.available());
        for (String tag : LanguagePack.available()) {
            assertEquals(tag, LanguagePack.of(tag).tag());
        }
    }

    @Test
    void aRegionalTagUsesItsLanguage() {
        assertEquals("nl", LanguagePack.of("nl-NL").tag());
    }

    @Test
    void aKeyInTwoFilesIsRefused() {
        Properties into = new Properties();
        into.setProperty("weekdays", "a");
        Properties add = new Properties();
        add.setProperty("weekdays", "b");
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> LanguagePack.merge(into, add, "text/en/weekdays.properties"));
        assertEquals("text/en/weekdays.properties: the key weekdays is in two files", e.getMessage());
    }

    @Test
    void everyLanguageHasItsWeekdaysAndStopWords() {
        for (String tag : LanguagePack.available()) {
            assertTrue(LanguagePack.of(tag).has("weekdays") && LanguagePack.of(tag).has("stopwords"), tag);
        }
    }

    @Test
    void missingKeyThrows() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> LanguagePack.of("en").text("no.such.key"));
        assertTrue(e.getMessage().contains("no.such.key"), e.getMessage());
    }

    @Test
    void everyKeyExistsInEveryLanguage() throws IOException {
        assertEquals(raw("nl").stringPropertyNames(), raw("en").stringPropertyNames());
    }

    @Test
    void noTemplateHasAnUnknownSlot() throws IOException {
        for (String tag : LanguagePack.available()) {
            Properties p = raw(tag);
            for (String key : p.stringPropertyNames()) {
                Matcher m = SLOT.matcher(p.getProperty(key));
                while (m.find()) {
                    assertTrue(SLOTS.contains(m.group(1)), tag + " " + key + " has slot {" + m.group(1) + "}");
                }
            }
        }
    }

    @Test
    void weekdaysStartOnMonday() {
        LanguagePack en = LanguagePack.of("en");
        assertEquals(en.list("weekdays").get(0), en.weekday(DayOfWeek.MONDAY));
        assertEquals(en.list("weekdays").get(6), en.weekday(DayOfWeek.SUNDAY));
        assertEquals(7, LanguagePack.of("nl").list("weekdays").size());
    }

}
