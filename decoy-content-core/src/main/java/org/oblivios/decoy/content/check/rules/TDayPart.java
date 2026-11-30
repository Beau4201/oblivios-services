// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.surface.SmsThread;

/**
 * {@code T-DAYPART}: a message that says a part of the day ("in the evening") in the words CLDR writes for it, written
 * when the day is in another part by the day period rules of the language ({@code daypart.<PART>.words}, {@code .from},
 * {@code .until} of the language data). Only those phrases are judged: CLDR holds no greeting, and a bare noun such as
 * "evening" is right at any hour ("see you this evening"). The hour is the local time at which the writer sent it.
 */
public final class TDayPart implements ExaminerRule {
    private static final String[] PARTS = {"MORNING", "AFTERNOON", "EVENING", "NIGHT"};
    private static final Pattern BETWEEN = Pattern.compile("[^\\p{L}\\p{N}]+");

    @Override
    public String id() {
        return "T-DAYPART";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        LanguagePack lang = LanguagePack.of(persona.language());
        for (SmsThread t : v.people().threads()) {
            for (SmsMessage m : t.messages()) {
                List<String> words = words(m.body());
                LocalTime at = LocalTime.ofInstant(m.sent(), persona.inputs().zone());
                int minute = at.getHour() * 60 + at.getMinute();
                for (String part : PARTS) {
                    int from = Integer.parseInt(lang.text("daypart." + part + ".from"));
                    int until = Integer.parseInt(lang.text("daypart." + part + ".until"));
                    boolean inside = from <= until ? minute >= from && minute < until : minute >= from || minute < until;
                    if (!inside && contains(words, words(lang.text("daypart." + part + ".words")))) {
                        out.add(new Violation(id(), "'" + Checks.shown(m.body()) + "' says " + part + " at " + at));
                    }
                }
            }
        }
    }

    private static List<String> words(String text) {
        return Arrays.stream(BETWEEN.split(text.toLowerCase(Locale.ROOT))).filter(w -> !w.isEmpty()).toList();
    }

    private static boolean contains(List<String> words, List<String> phrase) {
        for (int from = 0; from + phrase.size() <= words.size(); from++) {
            if (words.subList(from, from + phrase.size()).equals(phrase)) {
                return true;
            }
        }
        return false;
    }
}
