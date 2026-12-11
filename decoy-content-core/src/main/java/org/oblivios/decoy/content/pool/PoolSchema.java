// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.lang.LanguagePack;

/**
 * The rules a pool conversation must meet (format versions 1 and 2; the annotations of format 2 are held to the rules of
 * {@link #annotations}). A one-to-one conversation has two sides and 15 to 40
 * messages over days 0 to 2; a group has three to eight sides, a group kind and 15 to 60 messages over days 0 to 6, in
 * which the persona and at least two others write. Texts carry names, places and clubs only as slots, and no number,
 * address or link that could reach a real person.
 */
public final class PoolSchema {
    /** A rule a conversation breaks; {@code message} is the index of the message, or -1 for the header. */
    record Problem(int message, String text) {}

    /** The most annotations one conversation carries (format 2). */
    static final int MAX_ANNOTATIONS = 200;

    private static final Pattern SITUATION = Pattern.compile("[a-z0-9-]+");
    private static final Pattern SLOT = Pattern.compile("\\{([^{}]*)\\}");
    // six digits, also with up to two of a space, full stop, dash, bracket or slash between them
    private static final Pattern DIGITS = Pattern.compile("\\d(?:[ \\u00a0.\\-()/]{0,2}\\d){5,}");
    // an account number as it is printed: two capitals, two digits and at least two groups of four
    private static final Pattern IBAN = Pattern.compile("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){2,}");
    // a bare domain needs no scheme: a name, a full stop and a common top level domain [assumption]
    private static final Pattern LINK = Pattern.compile(
            "(?i)http|www\\.|[\\p{L}\\p{N}]\\.(?:com|net|org|nl|be|de|eu|info|io|co|uk|fr|me|app)(?![\\p{L}\\p{N}])");
    private static final Pattern ADDRESS = Pattern.compile("@\\p{L}");
    private static final Set<String> SLOTS = new HashSet<>();

    static {
        for (Slot s : Slot.values()) {
            SLOTS.add(s.name());
        }
    }

    private PoolSchema() {}

    /** Every rule the conversation breaks, in reading order; empty when it passes. */
    public static List<String> check(PoolConversation c) {
        return problems(c).stream().map(p -> (p.message() < 0 ? "header" : "message " + (p.message() + 1)) + ": " + p.text()).toList();
    }

    static List<Problem> problems(PoolConversation c) {
        List<Problem> out = new ArrayList<>();
        if (!LanguagePack.available().contains(c.language())) {
            out.add(new Problem(-1, "language '" + c.language() + "' has no data"));
        }
        if (c.situation() == null || !SITUATION.matcher(c.situation()).matches()) {
            out.add(new Problem(-1, "situation id '" + c.situation() + "' is not [a-z0-9-]+"));
        }
        int n = c.sides().size();
        if (n < 2 || n > 8) {
            out.add(new Problem(-1, n + " sides: a conversation has 2 to 8"));
        }
        for (int i = 0; i < n; i++) {
            PoolSide s = c.sides().get(i);
            if (s.letter() != (char) ('A' + i)) {
                out.add(new Problem(-1, "side " + (i + 1) + " is '" + s.letter() + "', expected '" + (char) ('A' + i) + "'"));
            }
            if ((i == 0) != (s.relation() == null)) {
                out.add(new Problem(-1, i == 0 ? "side A is the persona and has no relation" : "side " + s.letter() + " has no relation"));
            }
            if (s.age() == null || s.gender() == null || s.register() == null) {
                out.add(new Problem(-1, "side " + s.letter() + " lacks a label"));
            }
        }
        boolean group = n > 2;
        if (group != c.isGroup()) {
            out.add(new Problem(-1, group ? n + " sides need a group kind" : "a group kind needs more than two sides"));
        }
        int min = 15;
        int max = group ? 60 : 40;
        int lastDay = group ? 6 : 2;
        if (c.messages().size() < min || c.messages().size() > max) {
            out.add(new Problem(-1, c.messages().size() + " messages, the rule is " + min + " to " + max));
        }
        Set<Character> writers = new HashSet<>();
        for (PoolMessage m : c.messages()) {
            writers.add(m.side());
        }
        if (!group && n == 2 && writers.size() < 2) {
            out.add(new Problem(-1, "only one side writes"));
        }
        if (group && (!writers.contains('A') || writers.size() < 3)) {
            out.add(new Problem(-1, "the persona and at least two others must write in a group"));
        }
        int previous = -1;
        for (int i = 0; i < c.messages().size(); i++) {
            PoolMessage m = c.messages().get(i);
            int at = m.day() * 1440 + m.minute();
            if (m.day() < 0 || m.day() > lastDay) {
                out.add(new Problem(i, "day " + m.day() + " outside 0 to " + lastDay));
            }
            if (m.minute() < 0 || m.minute() >= 1440) {
                out.add(new Problem(i, "minute " + m.minute() + " outside the day"));
            }
            if (at < previous) {
                out.add(new Problem(i, "time goes back"));
            }
            previous = Math.max(previous, at);
            if (m.side() < 'A' || m.side() >= 'A' + n) {
                out.add(new Problem(i, "side " + m.side() + " is not a side of the conversation"));
            }
            text(m.text(), i, out);
        }
        annotations(c, out);
        return out;
    }

    /**
     * What the annotations (format 2) say about the conversation: the format and the count, a message that exists, a phrase
     * that stands in its message, sides the conversation has, an event id once, a medium of an event that exists. Problems are
     * reported on the header, with the number of the message in the text.
     */
    private static void annotations(PoolConversation c, List<Problem> out) {
        if (c.format() != 1 && c.format() != 2) {
            out.add(new Problem(-1, "format " + c.format() + " is neither 1 nor 2"));
        } else if (c.format() == 1 && !c.annotations().isEmpty()) {
            out.add(new Problem(-1, "annotations in a conversation of format 1"));
        }
        if (c.annotations().size() > MAX_ANNOTATIONS) {
            out.add(new Problem(-1, c.annotations().size() + " annotations, the bound is " + MAX_ANNOTATIONS));
        }
        int sides = c.sides().size();
        Set<String> events = new HashSet<>();
        for (Annotation a : c.annotations()) {
            if (a instanceof EventNote e && !events.add(e.id())) {
                out.add(new Problem(-1, "annotation @" + e.message() + ": event id '" + e.id() + "' twice"));
            }
        }
        for (Annotation a : c.annotations()) {
            String at = "annotation @" + a.message() + " (" + a.getClass().getSimpleName() + "): ";
            if (a.message() < 1 || a.message() > c.messages().size()) {
                out.add(new Problem(-1, at + "the conversation has no message " + a.message()));
                continue;
            }
            List<String> wrong = new ArrayList<>();
            if (a instanceof TimeNote t) {
                if (!c.messages().get(t.message() - 1).text().contains(t.phrase())) {
                    wrong.add("the phrase '" + t.phrase() + "' is not in the message");
                }
            } else if (a instanceof PresenceNote p) {
                side(p.side(), sides, wrong);
            } else if (a instanceof EventNote e) {
                if (e.by() != '\0') {
                    side(e.by(), sides, wrong);
                }
                e.who().stream().filter(w -> w.length() == 1).forEach(w -> side(w.charAt(0), sides, wrong));
            } else if (a instanceof ChangeNote ch) {
                if (ch.who().length() == 1) {
                    side(ch.who().charAt(0), sides, wrong);
                }
            } else if (a instanceof MoneyNote m) {
                side(m.from(), sides, wrong);
                if (m.to().length() == 1) {
                    side(m.to().charAt(0), sides, wrong);
                }
            } else if (a instanceof NeedNote n && n.event() != null && !events.contains(n.event())) {
                wrong.add("no event '" + n.event() + "' in the conversation");
            } else if (a instanceof MediaNote m) {
                side(m.by(), sides, wrong);
                if (m.event() != null && !events.contains(m.event())) {
                    wrong.add("no event '" + m.event() + "' in the conversation");
                }
            }
            wrong.forEach(w -> out.add(new Problem(-1, at + w)));
        }
    }

    private static void side(char letter, int sides, List<String> wrong) {
        if (letter < 'A' || letter >= 'A' + sides) {
            wrong.add("side " + letter + " is not a side of the conversation");
        }
    }

    private static void text(String t, int i, List<Problem> out) {
        if (t == null || t.isEmpty() || t.length() > 500) {
            out.add(new Problem(i, "text of " + (t == null ? 0 : t.length()) + " characters, the rule is 1 to 500"));
            return;
        }
        if (t.indexOf('\t') >= 0) {
            out.add(new Problem(i, "tab in the text"));
        }
        Matcher m = SLOT.matcher(t);
        while (m.find()) {
            if (!SLOTS.contains(m.group(1))) {
                out.add(new Problem(i, "unknown slot " + m.group()));
            }
        }
        String rest = SLOT.matcher(t).replaceAll("");
        if (rest.indexOf('{') >= 0 || rest.indexOf('}') >= 0) {
            out.add(new Problem(i, "unbalanced brace in '" + t + "'"));
        }
        contactData(t).forEach(found -> out.add(new Problem(i, found)));
    }

    /**
     * Whether a text holds a character that is not seen or that turns the direction of the text around it: a control
     * character other than a line break, or a mark of bidirectional text. A tab is one.
     */
    public static boolean hidden(String text) {
        return text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' || c == 0x061C || c == 0x200E || c == 0x200F
                || c >= 0x202A && c <= 0x202E || c >= 0x2066 && c <= 0x2069);
    }

    /** What in a text could reach a real person: 6 or more digits, an account number, a link or an address. */
    public static List<String> contactData(String text) {
        List<String> out = new ArrayList<>();
        if (DIGITS.matcher(text).find()) {
            out.add("a run of 6 or more digits");
        }
        if (IBAN.matcher(text).find()) {
            out.add("an account number");
        }
        if (LINK.matcher(text).find()) {
            out.add("a link");
        }
        if (ADDRESS.matcher(text).find()) {
            out.add("an address");
        }
        return out;
    }
}
