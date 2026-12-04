// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.style;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import org.oblivios.decoy.content.style.StyleVector.Caps;
import org.oblivios.decoy.content.style.StyleVector.Length;
import org.oblivios.decoy.content.style.StyleVector.Punctuation;
import org.oblivios.decoy.content.style.StyleVector.Register;

/**
 * The writing style rounds of the setup (ADR-415): each shows three short chats that differ in a few values, and the
 * owner picks the one most like the persona, or none. The texts are in {@code style-rounds/<language>.properties}.
 */
public final class StyleRounds {
    /** One chat of a round: the persona's messages and what picking it says. */
    public record Option(List<String> messages, StylePicks picks) {}

    /** {@code incoming} is the message answered, or {@code null}. */
    public record Round(String incoming, List<Option> options) {}

    private static final String DIR = "/org/oblivios/decoy/content/data/style-rounds/";

    /** What each chat of each round sets; the emoji rates above 0 are {@code [assumption]}. */
    private static final List<List<StylePicks>> VALUES = List.of(
            List.of(register(Register.NEUTRAL), register(Register.CASUAL), register(Register.STREET)),
            List.of(marks(Caps.STANDARD, Punctuation.FULL), marks(Caps.STANDARD, Punctuation.LIGHT),
                    marks(Caps.LOWER, Punctuation.NONE)),
            List.of(size(Length.LONG, 1), size(Length.SHORT, 1), size(Length.SHORT, 3)),
            List.of(emoji(0), emoji(0.3), emoji(1.0)));

    private StyleRounds() {}

    /** The rounds in the language of a BCP 47 tag; none for a language without them. */
    public static List<Round> of(String tag) {
        String language = Locale.forLanguageTag(tag).getLanguage();
        Properties texts = new Properties();
        try (InputStream in = StyleRounds.class.getResourceAsStream(DIR + language + ".properties")) {
            if (in == null) {
                return List.of();
            }
            try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                texts.load(r);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the style rounds of " + language, e);
        }
        List<Round> out = new ArrayList<>();
        for (int i = 0; i < VALUES.size(); i++) {
            String key = "round." + (i + 1) + ".";
            List<Option> options = new ArrayList<>();
            for (int j = 0; j < VALUES.get(i).size(); j++) {
                String name = key + (char) ('a' + j);
                String messages = texts.getProperty(name);
                if (messages == null) {
                    throw new IllegalStateException("style rounds of " + language + " have no key " + name);
                }
                options.add(new Option(List.of(messages.split("\\|")), VALUES.get(i).get(j)));
            }
            out.add(new Round(texts.getProperty(key + "incoming"), List.copyOf(options)));
        }
        return List.copyOf(out);
    }

    private static StylePicks register(Register r) {
        return new StylePicks(r, null, null, null, null, null, null, null);
    }

    private static StylePicks marks(Caps caps, Punctuation punctuation) {
        return new StylePicks(null, caps, punctuation, null, null, null, null, null);
    }

    private static StylePicks size(Length length, int burst) {
        return new StylePicks(null, null, null, null, burst, length, null, null);
    }

    private static StylePicks emoji(double rate) {
        return new StylePicks(null, null, null, rate, null, null, null, null);
    }
}
