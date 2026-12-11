// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.text.DecimalFormatSymbols;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.lang.LanguagePack;

/**
 * Holds a conversation of format 2 to what its text says: every time phrase, slot and media marker of a message has the
 * annotation that gives its fact, and an event that the talk announces lies where the words put it. The phrases come
 * from the language data ({@code gate.time.phrases}, {@code gate.future.phrases} and {@code gate.now.phrases}, written
 * from CLDR; a {@code {0}} in a phrase is a number). There is no list of words for calls, photographs or payments
 * (ADR-369): what such a list would catch is for the judge of the pool and the owner's reading.
 */
public final class AnnotationGate {
    private static final Pattern SLOT_OR_MARKER = Pattern.compile("\\{[A-Z_]+\\}|\\[[^\\]]*]");
    private static final Pattern BETWEEN = Pattern.compile("[^\\p{L}\\p{N}]+");
    /** How near to its message an event of "now" lies, [assumption]. */
    private static final int NOW_MINUTES = 30;

    private AnnotationGate() {}

    /** Every fact of the text that has no annotation, or an annotation that the text contradicts; empty when it passes. */
    public static List<String> findings(PoolConversation c, LanguagePack lang) {
        List<List<String>> time = entries(lang, "gate.time.phrases");
        List<List<String>> future = entries(lang, "gate.future.phrases");
        List<List<String>> now = entries(lang, "gate.now.phrases");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < c.messages().size(); i++) {
            int n = i + 1;
            PoolMessage message = c.messages().get(i);
            String text = message.text();
            String lower = text.toLowerCase(Locale.ROOT);
            String at = "message " + n + ": ";
            List<Annotation> notes = c.annotations().stream().filter(a -> a.message() == n).toList();
            List<String> words = words(text);
            for (String phrase : found(words, time)) {
                if (notes.stream().noneMatch(a -> a instanceof TimeNote t && String.join(" ", words(t.phrase())).equals(phrase))) {
                    out.add(at + "the phrase '" + phrase + "' has no time annotation");
                }
            }
            if (text.contains("{NAME_OTHER}") && notes.stream().noneMatch(a -> a instanceof RoleNote r && r.slot() == Slot.NAME_OTHER)) {
                out.add(at + "{NAME_OTHER} has no role annotation");
            }
            if (text.contains("{AMOUNT}") && notes.stream().noneMatch(a -> a instanceof MoneyNote)) {
                out.add(at + "{AMOUNT} has no money annotation");
            }
            if (text.contains("{DAY}") && notes.stream().noneMatch(a -> a instanceof TimeNote t && t.phrase().equals("{DAY}"))) {
                out.add(at + "{DAY} has no time annotation with its day");
            }
            if (text.contains("{TIME}") && notes.stream().noneMatch(a -> a instanceof TimeNote t && t.phrase().equals("{TIME}") && t.at() != null)) {
                out.add(at + "{TIME} has no time annotation with its clock time");
            }
            if (lower.contains("[photo]") && notes.stream().noneMatch(a -> a instanceof MediaNote m && m.kind() == MediaNote.Kind.PHOTO
                    || a instanceof EventNote e && e.leaves().contains(Trace.PHOTO))) {
                out.add(at + "the marker [photo] has no media annotation");
            }
            if (lower.contains("[video]") && notes.stream().noneMatch(a -> a instanceof MediaNote m && m.kind() == MediaNote.Kind.VIDEO)) {
                out.add(at + "the marker [video] has no media annotation");
            }
            if (lower.contains("[voice") && notes.stream().noneMatch(a -> a instanceof MediaNote m && m.kind() == MediaNote.Kind.AUDIO)) {
                out.add(at + "the marker [voice ...] has no media annotation");
            }
            if (lower.contains("[sticker]") && notes.stream().noneMatch(a -> a instanceof MediaNote m && m.kind() == MediaNote.Kind.STICKER)) {
                out.add(at + "the marker [sticker] has no media annotation");
            }
            if (lower.contains("[link]") && notes.stream().noneMatch(a -> a instanceof MediaNote m && m.kind() == MediaNote.Kind.LINK)) {
                out.add(at + "the marker [link] has no media annotation");
            }
            boolean ahead = !found(words, future).isEmpty();
            boolean right = !found(words, now).isEmpty();
            LocalTime sent = LocalTime.of(message.minute() / 60, message.minute() % 60);
            for (Annotation a : notes) {
                if (a instanceof EventNote e) {
                    if (ahead && (e.dayOffset() < 0 || e.dayOffset() == 0 && e.at() != null && e.at().isBefore(sent))) {
                        out.add(at + "event " + e.id() + " lies before the message that announces it");
                    }
                    if (right && (e.dayOffset() != 0 || e.at() != null
                            && Math.abs(e.at().toSecondOfDay() / 60 - message.minute()) > NOW_MINUTES)) {
                        out.add(at + "event " + e.id() + " is not within " + NOW_MINUTES + " minutes of the message that says now");
                    }
                }
            }
        }
        return out;
    }

    /**
     * What a rewrite of the conversation lost: a message, a literal time phrase, the amount of a money note or a media
     * marker. The values that the plan filled in (names, days, clock times) are not in the pool text and cannot be
     * compared here.
     */
    public static List<String> sameFacts(PoolConversation source, FilledConversation rewritten, LanguagePack lang) {
        List<String> out = new ArrayList<>();
        int count = source.messages().size();
        if (rewritten.messages().size() != count) {
            out.add("the rewrite has " + rewritten.messages().size() + " messages, the source " + count);
            return out;
        }
        for (int i = 0; i < count; i++) {
            String body = rewritten.messages().get(i).body().toLowerCase(Locale.ROOT);
            for (String marker : markers(source.messages().get(i).text().toLowerCase(Locale.ROOT))) {
                if (!body.contains(marker)) {
                    out.add("message " + (i + 1) + ": the marker " + marker + " is gone");
                }
            }
        }
        char separator = DecimalFormatSymbols.getInstance(Locale.forLanguageTag(lang.tag())).getDecimalSeparator();
        for (Annotation a : source.annotations()) {
            if (a.message() < 1 || a.message() > count) {
                continue;
            }
            String body = rewritten.messages().get(a.message() - 1).body();
            if (a instanceof TimeNote t && !t.phrase().startsWith("{") && !body.toLowerCase(Locale.ROOT).contains(t.phrase().toLowerCase(Locale.ROOT))) {
                out.add("message " + a.message() + ": the phrase '" + t.phrase() + "' is gone");
            }
            if (a instanceof MoneyNote m && forms(m.value(), separator).stream().noneMatch(f -> containsNumber(body, f))) {
                out.add("message " + a.message() + ": the amount " + m.value() + " is gone");
            }
        }
        return out;
    }

    private static List<List<String>> entries(LanguagePack lang, String key) {
        return lang.list(key).stream().map(e -> List.of(e.toLowerCase(Locale.ROOT).split(" "))).toList();
    }

    /** The words of a text in lower case; slots and media markers are no words. */
    private static List<String> words(String text) {
        return Arrays.stream(BETWEEN.split(SLOT_OR_MARKER.matcher(text).replaceAll(" ").toLowerCase(Locale.ROOT)))
                .filter(w -> !w.isEmpty()).toList();
    }

    /** Each place where a phrase stands in the words, as the words it covers; a {@code {0}} stands for a number. */
    private static Set<String> found(List<String> words, List<List<String>> phrases) {
        Set<String> out = new LinkedHashSet<>();
        for (List<String> phrase : phrases) {
            for (int from = 0; from + phrase.size() <= words.size(); from++) {
                boolean same = true;
                for (int k = 0; same && k < phrase.size(); k++) {
                    String word = words.get(from + k);
                    same = phrase.get(k).equals("{0}") ? word.chars().allMatch(Character::isDigit) : phrase.get(k).equals(word);
                }
                if (same) {
                    out.add(String.join(" ", words.subList(from, from + phrase.size())));
                }
            }
        }
        return out;
    }

    private static List<String> markers(String lower) {
        List<String> out = new ArrayList<>();
        for (int open = lower.indexOf('['); open >= 0; ) {
            int close = lower.indexOf(']', open);
            if (close < 0) {
                break;
            }
            out.add(lower.substring(open, close + 1));
            open = lower.indexOf('[', close);
        }
        return out;
    }

    /** How an amount of the money note may stand in a text: with a point or the separator of the language, whole when it has no cents. */
    private static List<String> forms(String value, char separator) {
        List<String> out = new ArrayList<>(List.of(value, value.replace('.', separator)));
        int dot = value.indexOf('.');
        if (dot >= 0 && value.substring(dot + 1).chars().allMatch(ch -> ch == '0')) {
            out.add(value.substring(0, dot));
        }
        return out;
    }

    /** Whether the text holds the number as a whole number, not as the end or the start of a longer one. */
    private static boolean containsNumber(String text, String number) {
        for (int at = text.indexOf(number); at >= 0; at = text.indexOf(number, at + 1)) {
            int end = at + number.length();
            boolean before = at > 0 && (Character.isDigit(text.charAt(at - 1))
                    || at > 1 && isPoint(text.charAt(at - 1)) && Character.isDigit(text.charAt(at - 2)));
            boolean after = end < text.length() && (Character.isDigit(text.charAt(end))
                    || end + 1 < text.length() && isPoint(text.charAt(end)) && Character.isDigit(text.charAt(end + 1)));
            if (!before && !after) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPoint(char c) {
        return c == '.' || c == ',';
    }
}
