// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.style;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.surface.SmsMessage;

/**
 * The slips people make while typing, added on the phone to a placed conversation, so that the same slip is not on every
 * decoy. A rewrite stays free of them: this runs after it. Each writer slips by the {@code typoRate} of its style; the
 * kinds and the 50/50 use of the language's spelling slips are those of {@code tools/decoy-pool/typos.py}, whose
 * numbers were read in real chats. Markers of media, the strings in {@code keep} (names and places the plan filled in),
 * numbers, emoji and laughs stay as they are.
 */
public final class Typos {
    /** The share of the slips of one word that a message with the right word follows, [assumption] as the next five. */
    private static final double CORRECTED = 0.08;
    /** A message of fewer words gets this share of its writer's rate, [assumption]. */
    private static final int SHORT_WORDS = 4;
    /** From a slip to its correction, [assumption]. */
    private static final int CORRECTION_SECONDS_FROM = 3;
    private static final int CORRECTION_SECONDS_TO = 15;
    /** The weights of the kinds of a slip and of a lost space, [assumption]. */
    private static final int[] KIND_WEIGHT = {35, 25, 15, 15};
    private static final int SPACE_WEIGHT = 10;
    /** Nobody sends two messages closer than this, as the placer holds its own, [assumption]. */
    private static final int GAP_SECONDS = 2;
    private static final String LETTER_OR_DIGIT = "\\p{L}\\p{N}_'’";
    private static final Pattern WORD = Pattern.compile("(?<![" + LETTER_OR_DIGIT + "])\\p{L}{3,}(?![" + LETTER_OR_DIGIT + "])");
    private static final Pattern GAP = Pattern.compile("(?<=\\p{L}) (?=\\p{L})");
    private static final Pattern LAUGH = Pattern.compile("(?i)^(?:(?:ha|hi|he){2,}h?|lol)$");

    private Typos() {}

    /** As {@link #apply(FilledConversation, StyleBook, LanguagePack, Set, Instant, RandomGenerator)}, with no end of time. */
    public static FilledConversation apply(FilledConversation c, StyleBook styles, LanguagePack lang, Set<String> keep, RandomGenerator r) {
        return apply(c, styles, lang, keep, Instant.MAX, r);
    }

    /**
     * The conversation with the slips of its writers; the messages that come back are in the order of the conversation. A
     * correction comes before the message that follows and not after {@code now}, or not at all.
     */
    public static FilledConversation apply(FilledConversation c, StyleBook styles, LanguagePack lang, Set<String> keep, Instant now,
            RandomGenerator r) {
        List<String[]> slips = lang.list("typo.slips").stream().map(s -> s.split("=", 2)).toList();
        Map<Character, String> keyboard = new HashMap<>();
        for (String entry : lang.list("typo.keyboard")) {
            keyboard.put(entry.charAt(0), entry.substring(2));
        }
        Pattern protectedSpan = protectedSpans(keep);
        List<SmsMessage> out = new ArrayList<>();
        for (int i = 0; i < c.messages().size(); i++) {
            SmsMessage m = c.messages().get(i);
            StyleVector writer = m.incoming() ? styles.contacts().get(c.group() == null ? c.contactIds().get(0) : m.from()) : styles.persona();
            double rate = writer == null ? 0 : writer.typoRate();
            double chance = rate / (m.body().trim().split("\\s+").length >= SHORT_WORDS ? 1 : 2);
            String body = m.body();
            String fix = null;
            if (r.nextDouble() < chance) {
                Slipped s = slip(body, slips, keyboard, protectedSpan, r);
                body = s.text();
                fix = s.fix();
            }
            out.add(with(m, body, 0));
            if (fix != null && r.nextDouble() < CORRECTED) {
                int later = CORRECTION_SECONDS_FROM + r.nextInt(CORRECTION_SECONDS_TO - CORRECTION_SECONDS_FROM + 1);
                long room = i + 1 < c.messages().size()
                        ? Duration.between(m.at(), c.messages().get(i + 1).at()).getSeconds() - GAP_SECONDS : later;
                if (!now.equals(Instant.MAX)) {
                    room = Math.min(room, Duration.between(m.at(), now).getSeconds());
                }
                if (Math.min(later, room) >= CORRECTION_SECONDS_FROM) {
                    out.add(with(m, "*" + fix, (int) Math.min(later, room)));
                }
            }
        }
        return c.with(out, c.rewritten());
    }

    private static SmsMessage with(SmsMessage m, String body, int later) {
        Duration d = Duration.ofSeconds(later);
        return new SmsMessage(m.at().plus(d), m.sent().plus(d), m.incoming(), body, m.read(), m.from(), m.status(), m.mediaKey(), m.origin());
    }

    /** A media marker, or one of the strings to keep, longest first so that a name inside another does not cut it. */
    private static Pattern protectedSpans(Set<String> keep) {
        String kept = keep.stream().filter(s -> !s.isBlank()).sorted(Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote).collect(Collectors.joining("|"));
        return Pattern.compile("(\\[[^\\]]*\\])" + (kept.isEmpty() ? "" : "|(" + kept + ")"));
    }

    private record Slipped(String text, String fix) {}

    /** One slip in the text, and the word to correct it with; null when no single word is at fault. */
    private static Slipped slip(String text, List<String[]> slips, Map<Character, String> keyboard, Pattern protectedSpan, RandomGenerator r) {
        List<String> parts = split(text, protectedSpan);
        for (String[] pair : slips) {
            List<int[]> found = targets(parts, Pattern.compile("\\b" + Pattern.quote(pair[0]) + "\\b"), false);
            if (!found.isEmpty() && r.nextDouble() < 0.5) {
                int[] at = found.get(r.nextInt(found.size()));
                return new Slipped(put(parts, at, pair[1]), pair[0]);
            }
        }
        List<int[]> words = targets(parts, WORD, true);
        words.removeIf(w -> LAUGH.matcher(parts.get(w[0]).substring(w[1], w[2])).matches());
        List<int[]> gaps = targets(parts, GAP, false);
        int kinds = KIND_WEIGHT[0] + KIND_WEIGHT[1] + KIND_WEIGHT[2] + KIND_WEIGHT[3] + SPACE_WEIGHT;
        if (!gaps.isEmpty() && (words.isEmpty() || r.nextDouble() < (double) SPACE_WEIGHT / kinds)) {
            return new Slipped(put(parts, gaps.get(r.nextInt(gaps.size())), ""), null);
        }
        if (words.isEmpty()) {
            return new Slipped(text, null);
        }
        int[] at = words.get(r.nextInt(words.size()));
        String word = parts.get(at[0]).substring(at[1], at[2]);
        return new Slipped(put(parts, at, slipWord(word, keyboard, r)), word);
    }

    /** The text cut at the protected spans: the free parts at even places, the protected at odd. */
    private static List<String> split(String text, Pattern protectedSpan) {
        List<String> parts = new ArrayList<>();
        Matcher m = protectedSpan.matcher(text);
        int from = 0;
        while (m.find()) {
            parts.add(text.substring(from, m.start()));
            parts.add(m.group());
            from = m.end();
        }
        parts.add(text.substring(from));
        return parts;
    }

    /** Every match of the pattern in the free parts, as {part, start, end}; with {@code lowerRest} only a word whose rest is lower case. */
    private static List<int[]> targets(List<String> parts, Pattern pattern, boolean lowerRest) {
        List<int[]> out = new ArrayList<>();
        for (int n = 0; n < parts.size(); n += 2) {
            Matcher m = pattern.matcher(parts.get(n));
            while (m.find()) {
                String rest = m.group().substring(Math.min(1, m.group().length()));
                if (!lowerRest || rest.equals(rest.toLowerCase(Locale.ROOT))) {
                    out.add(new int[] {n, m.start(), m.end()});
                }
            }
        }
        return out;
    }

    private static String put(List<String> parts, int[] at, String replacement) {
        List<String> changed = new ArrayList<>(parts);
        String part = changed.get(at[0]);
        changed.set(at[0], part.substring(0, at[1]) + replacement + part.substring(at[2]));
        return String.join("", changed);
    }

    /** The word with one keyboard slip after its first letter. */
    private static String slipWord(String word, Map<Character, String> keyboard, RandomGenerator r) {
        for (int attempt = 0; attempt < 100; attempt++) {
            int roll = r.nextInt(KIND_WEIGHT[0] + KIND_WEIGHT[1] + KIND_WEIGHT[2] + KIND_WEIGHT[3]);
            int kind = roll < KIND_WEIGHT[0] ? 0 : roll < KIND_WEIGHT[0] + KIND_WEIGHT[1] ? 1 : roll < KIND_WEIGHT[0] + KIND_WEIGHT[1] + KIND_WEIGHT[2] ? 2 : 3;
            int i = 1 + r.nextInt(word.length() - 1);
            String near = keyboard.get(Character.toLowerCase(word.charAt(i)));
            String out = null;
            if (kind == 0 && near != null) {
                out = word.substring(0, i) + near.charAt(r.nextInt(near.length())) + word.substring(i + 1);
            } else if (kind == 1) {
                out = word.substring(0, i) + word.substring(i + 1);
            } else if (kind == 2 && i + 1 < word.length()) {
                out = word.substring(0, i) + word.charAt(i + 1) + word.charAt(i) + word.substring(i + 2);
            } else if (kind == 3) {
                String pool = word.charAt(i) + (near == null ? "" : near);
                out = word.substring(0, i) + pool.charAt(r.nextInt(pool.length())) + word.substring(i);
            }
            if (out != null && !out.equals(word)) {
                return out;
            }
        }
        return word + word.charAt(word.length() - 1);
    }
}
