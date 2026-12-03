// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import java.time.Month;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.pool.PoolSchema;

/**
 * What a bundle line may not hold ({@code B-FACT}): a slot its kind does not allow, a name outside a slot, anything that
 * could reach a real person, and a weekday, date or clock time written out. The entity scan comes from the caller, the
 * pool gate. A line that presumes a fact without its tag is for the bundle judge and the owner's reading (ADR-354); the
 * one exception a script can see is the child slot.
 */
public final class BundleGate {
    /** A name of a contact group, or the word behind a saved name, is a word or two. {@code [assumption]} */
    public static final int MAX_CONTACT_CHARS = 30;
    private static final Pattern SLOT = Pattern.compile("\\{([^{}]*)\\}");
    // a clock time, a date in figures, or a year
    private static final Pattern WHEN = Pattern.compile(
            "\\b\\d{1,2}[:.h]\\d{2}\\b|\\b\\d{1,2}[-/]\\d{1,2}\\b|\\b(19|20)\\d\\d\\b");

    private BundleGate() {}

    public static List<String> findings(Bundle bundle, LanguagePack lang, Function<String, List<String>> names) {
        List<Pattern> days = days(lang);
        Pattern sum = sum(lang);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < bundle.lines().size(); i++) {
            BundleLine line = bundle.lines().get(i);
            String at = "line " + (i + 1) + " (" + line.kind() + "): ";
            String plain = SLOT.matcher(line.text()).replaceAll(" ");
            Matcher slot = SLOT.matcher(line.text());
            while (slot.find()) {
                if (line.kind().slots().stream().noneMatch(s -> s.name().equals(slot.group(1)))) {
                    out.add(at + "the slot " + slot.group() + " is not one of this kind");
                }
            }
            if (line.kind().store() != BundleKind.Store.MAIL) { // a mail repeats its day in the subject and the body
                for (BundleKind.Slot s : line.kind().slots()) {
                    String written = "{" + s.name() + "}";
                    if (line.text().indexOf(written) != line.text().lastIndexOf(written)) {
                        out.add(at + "the slot " + written + " twice, and a slot has one value");
                    }
                }
            }
            sum.matcher(plain).results().findFirst()
                    .ifPresent(m -> out.add(at + "a sum outside a slot: " + m.group()));
            if (plain.indexOf('{') >= 0 || plain.indexOf('}') >= 0) {
                out.add(at + "a brace that is no slot");
            }
            if (plain.contains("[presumes")) {
                out.add(at + "a tag inside the text");
            }
            if (line.text().contains("{CHILD}") && Stream.of(bundle.requires(), line.presumes(), line.kind().requires())
                    .noneMatch(facts -> facts.contains(Fact.CHILDREN))) {
                out.add(at + "{CHILD} without the fact CHILDREN");
            }
            if (line.kind().store() == BundleKind.Store.CONTACT
                    && (line.text().length() > MAX_CONTACT_CHARS || line.text().contains("\n"))) {
                out.add(at + "a word of a contact is one line of at most " + MAX_CONTACT_CHARS + " characters");
            }
            BundleKind.Store store = line.kind().store();
            if ((store == BundleKind.Store.CALENDAR || store == BundleKind.Store.ALARM || store == BundleKind.Store.SEARCH)
                    && line.text().contains("\n")) {
                out.add(at + "the title of an entry, an alarm and a search is one line");
            }
            PoolSchema.contactData(plain).forEach(found -> out.add(at + found));
            names.apply(plain).forEach(found -> out.add(at + found));
            days.stream().map(p -> p.matcher(plain)).filter(Matcher::find).findFirst()
                    .ifPresent(m -> out.add(at + "a day, date or time outside a slot: " + m.group()));
        }
        return out;
    }

    /** A figure beside a currency sign or an ISO 4217 code, or before a name of a currency from the language data. */
    private static Pattern sum(LanguagePack lang) {
        String codes = "EUR|GBP|USD";
        String names = lang.list("gate.currencies").stream().map(Pattern::quote).collect(Collectors.joining("|"));
        return Pattern.compile("(\\p{Sc}|(?<!\\p{L})(" + codes + "))\\s?\\d+|\\b\\d+\\s?(\\p{Sc}|(" + codes + "|" + names + ")(?!\\p{L}))",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    /** The weekdays of the language, and a number beside one of the platform's month names of the language. */
    private static List<Pattern> days(LanguagePack lang) {
        // shortcut: short forms of a weekday are ordinary words in some languages and pass; the judge reads them
        String weekdays = lang.list("weekdays").stream().map(Pattern::quote).collect(Collectors.joining("|"));
        Locale locale = Locale.forLanguageTag(lang.tag());
        String months = Stream.of(Month.values()).map(m -> Pattern.quote(m.getDisplayName(TextStyle.FULL, locale)))
                .collect(Collectors.joining("|"));
        int flags = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        return List.of(WHEN,
                Pattern.compile("(?<!\\p{L})(" + weekdays + ")(?!\\p{L})", flags),
                Pattern.compile("\\b\\d{1,2}\\s+(" + months + ")(?!\\p{L})|(?<!\\p{L})(" + months + ")\\s+\\d{1,2}\\b", flags));
    }
}
