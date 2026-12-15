// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.Month;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import org.oblivios.decoy.content.chronicle.DayKind;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.surface.Relation;

/**
 * Reads a pool file, format version 1 (UTF-8, one conversation per block):
 *
 * <pre>
 * #conv id=&lt;id&gt; sit=&lt;situation&gt; lang=&lt;tag&gt; group=&lt;GROUP_KIND&gt; rel=-/&lt;RELATION&gt;/... age=&lt;from&gt;-&lt;to&gt;/...
 *       gender=&lt;G&gt;/... reg=&lt;R&gt;/... topics=&lt;a,b&gt; requires=&lt;FACT,...&gt; mix=&lt;tag&gt;
 * &lt;day&gt; &lt;HH:MM&gt; &lt;A-H&gt; &lt;text&gt;
 * </pre>
 *
 * ({@code -} for an empty list; the header is one line). A byte-order mark and CRLF line ends are accepted. A
 * conversation with any error is skipped whole and gives one error that starts with its line; the rest is read.
 */
public final class PoolReader {
    private static final List<String> KEYS = List.of("id", "sit", "lang", "group", "rel", "age", "gender", "reg", "topics", "requires", "mix");

    private PoolReader() {}

    /** The most characters of a line that are read; a longer line refuses its conversation. */
    private static final int MAX_READ = 10_000;
    /** The most characters of an annotation line. */
    private static final int MAX_NOTE_LINE = 1_000;
    private static final int MAX_DAY_OFFSET = 366;

    private record Line(int number, String text, boolean over) {}

    /** A header or message that cannot be parsed. */
    private static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        final int line;

        Bad(int line, String message) {
            super(message);
            this.line = line;
        }
    }

    /** As {@link #read}, for the exchanges that are written after the set-up: they meet {@link LaterGate} instead. */
    public static PoolRead readLater(Reader in, Set<String> timeWords) {
        return read(in, c -> LaterGate.problems(c, timeWords).stream().map(p -> new PoolSchema.Problem(-1, p)).toList());
    }

    public static PoolRead read(Reader in) {
        return read(in, PoolSchema::problems);
    }

    private static PoolRead read(Reader in, Function<PoolConversation, List<PoolSchema.Problem>> rules) {
        List<PoolConversation> conversations = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Set<String> ids = new java.util.HashSet<>();
        List<Line> block = null;
        int format = 1;
        boolean started = false; // a #format line is the first line that is not blank
        try (BufferedReader r = new BufferedReader(in)) {
            Line raw;
            int number = 0;
            while ((raw = next(r, number + 1)) != null) {
                number++;
                String text = raw.text();
                if (number == 1 && text.startsWith("﻿")) {
                    text = text.substring(1);
                }
                if (!started && text.startsWith("#format")) {
                    format = formatOf(text);
                    if (format == 0) {
                        errors.add("line " + number + ": '" + clip(text) + "' is no pool format this reader knows (1 or 2)");
                        return new PoolRead(List.of(), errors);
                    }
                    started = true;
                    continue;
                }
                started |= !text.isBlank();
                if (text.startsWith("#conv")) {
                    flush(block, format, conversations, ids, errors, rules);
                    block = new ArrayList<>();
                    block.add(new Line(number, text, raw.over()));
                } else if (text.isBlank()) {
                    continue;
                } else if (block == null) {
                    errors.add("line " + number + ": text outside a conversation");
                } else {
                    block.add(new Line(number, text, raw.over()));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        flush(block, format, conversations, ids, errors, rules);
        return new PoolRead(conversations, errors);
    }

    /** 1 or 2 for {@code #format 1} and {@code #format 2}, else 0. */
    private static int formatOf(String text) {
        return switch (text.trim()) {
            case "#format 1" -> 1;
            case "#format 2" -> 2;
            default -> 0;
        };
    }

    /** At most 60 characters of a text that goes into an error. */
    private static String clip(String text) {
        return text.length() <= 60 ? text : text.substring(0, 60) + "...";
    }

    /**
     * Reads one line (LF, CR or CRLF ends) and keeps at most {@link #MAX_READ} characters of it: the rest of a longer line
     * is dropped as it is read and {@code over} is set, so an input line cannot fill the memory. {@code null} at the end.
     */
    private static Line next(BufferedReader r, int number) throws IOException {
        StringBuilder sb = new StringBuilder();
        boolean any = false;
        boolean over = false;
        int c;
        while ((c = r.read()) >= 0) {
            any = true;
            if (c == '\n') {
                break;
            }
            if (c == '\r') {
                r.mark(1);
                if (r.read() != '\n') {
                    r.reset();
                }
                break;
            }
            if (sb.length() < MAX_READ) {
                sb.append((char) c);
            } else {
                over = true;
            }
        }
        return any ? new Line(number, sb.toString(), over) : null;
    }

    private static void flush(List<Line> block, int format, List<PoolConversation> out, Set<String> ids, List<String> errors,
            Function<PoolConversation, List<PoolSchema.Problem>> rules) {
        if (block == null) {
            return;
        }
        try {
            PoolConversation c = parse(block, format);
            List<PoolSchema.Problem> problems = rules.apply(c);
            if (problems.isEmpty() && !ids.add(c.id())) {
                errors.add("line " + block.get(0).number() + ": " + c.id() + ": an id used twice");
            } else if (problems.isEmpty()) {
                out.add(c);
            } else {
                PoolSchema.Problem p = problems.get(0);
                int line = p.message() < 0 ? block.get(0).number() : block.get(p.message() + 1).number();
                errors.add("line " + line + ": " + c.id() + ": " + p.text());
            }
        } catch (Bad e) {
            errors.add("line " + e.line + ": " + e.getMessage());
        }
    }

    private static PoolConversation parse(List<Line> block, int format) throws Bad {
        for (Line l : block) {
            if (l.over()) {
                throw new Bad(l.number(), "a line of more than " + MAX_READ + " characters");
            }
            // a tab is left to the schema, which names its message
            if (PoolSchema.hidden(l.text().replace('\t', ' '))) {
                throw new Bad(l.number(), "a control character or a mark of text direction");
            }
        }
        Line head = block.get(0);
        int h = head.number();
        Map<String, String> v = new HashMap<>();
        String[] tokens = head.text().trim().split(" +");
        if (!tokens[0].equals("#conv")) {
            throw new Bad(h, "header does not start with #conv");
        }
        for (int i = 1; i < tokens.length; i++) {
            int eq = tokens[i].indexOf('=');
            if (eq <= 0) {
                throw new Bad(h, "header token '" + tokens[i] + "' is not key=value");
            }
            String key = tokens[i].substring(0, eq);
            if (!KEYS.contains(key)) {
                throw new Bad(h, "unknown header key '" + key + "'");
            }
            if (v.put(key, tokens[i].substring(eq + 1)) != null) {
                throw new Bad(h, "header key '" + key + "' twice");
            }
        }
        for (String key : KEYS) {
            if (!v.containsKey(key) || v.get(key).isEmpty()) {
                throw new Bad(h, "header lacks '" + key + "'");
            }
        }
        String id = v.get("id");
        String[] rel = v.get("rel").split("/", -1);
        String[] age = v.get("age").split("/", -1);
        String[] gender = v.get("gender").split("/", -1);
        String[] reg = v.get("reg").split("/", -1);
        int n = rel.length;
        if (age.length != n || gender.length != n || reg.length != n) {
            throw new Bad(h, id + ": rel, age, gender and reg have " + n + ", " + age.length + ", " + gender.length + " and "
                    + reg.length + " entries");
        }
        if (n > 26) {
            throw new Bad(h, id + ": " + n + " sides");
        }
        List<PoolSide> sides = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Relation relation = null;
            if (i == 0) {
                if (!rel[0].equals("-")) {
                    throw new Bad(h, id + ": side A is the persona, its relation is '-'");
                }
            } else {
                relation = value(Relation.class, rel[i], h, id);
                if (relation == Relation.SELF) {
                    throw new Bad(h, id + ": no side other than A is the persona");
                }
            }
            sides.add(new PoolSide((char) ('A' + i), relation, band(age[i], h, id), value(Gender.class, gender[i], h, id),
                    value(Register.class, reg[i], h, id)));
        }
        GroupKind group = v.get("group").equals("-") ? null : value(GroupKind.class, v.get("group"), h, id);
        List<String> topics = v.get("topics").equals("-") ? List.of() : List.of(v.get("topics").split(","));
        Set<Fact> requires = EnumSet.noneOf(Fact.class);
        if (!v.get("requires").equals("-")) {
            for (String f : v.get("requires").split(",")) {
                requires.add(value(Fact.class, f, h, id));
            }
        }
        String mix = v.get("mix").equals("-") ? "" : v.get("mix");

        List<PoolMessage> messages = new ArrayList<>();
        List<Annotation> annotations = new ArrayList<>();
        for (int i = 1; i < block.size(); i++) {
            Line line = block.get(i);
            if (line.text().startsWith("@")) {
                if (format < 2) {
                    throw new Bad(line.number(), id + ": an annotation in a file that is not format 2");
                }
                annotations.add(annotation(line, id));
            } else if (!annotations.isEmpty()) {
                throw new Bad(line.number(), id + ": a message after the annotations");
            } else {
                messages.add(message(line, id));
            }
        }
        return new PoolConversation(id, v.get("sit"), v.get("lang"), group, sides, topics, requires, mix, messages, format, annotations);
    }

    // ---- annotations (format 2): the syntax here, what they say about the conversation in PoolSchema ----

    private static Annotation annotation(Line line, String id) throws Bad {
        String text = line.text();
        int ln = line.number();
        if (text.length() > MAX_NOTE_LINE) {
            throw new Bad(ln, id + ": an annotation line of " + text.length() + " characters, the bound is " + MAX_NOTE_LINE);
        }
        String[] t = text.split(" ", -1);
        for (String token : t) {
            if (token.isEmpty()) {
                throw new Bad(ln, id + ": an empty token in an annotation line");
            }
        }
        int message = integer(t[0].substring(1), ln, id, "message number");
        if (message < 1 || t.length < 2) {
            throw new Bad(ln, id + ": '" + clip(text) + "' needs a message number from 1 and a kind");
        }
        return switch (t[1]) {
            case "time" -> time(text, message, ln, id);
            case "days" -> days(t, message, ln, id);
            case "presence" -> presence(t, message, ln, id);
            case "event" -> event(t, message, ln, id);
            case "role" -> role(t, message, ln, id);
            case "change" -> change(t, message, ln, id);
            case "money" -> money(t, message, ln, id);
            case "media" -> media(t, message, ln, id);
            case "needs" -> needs(t, message, ln, id);
            case "entry" -> entry(text, t, message, ln, id);
            default -> throw new Bad(ln, id + ": unknown annotation kind '" + clip(t[1]) + "'");
        };
    }

    private static Annotation time(String text, int message, int ln, String id) throws Bad {
        String open = text.substring(0, text.indexOf(' ')) + " time \"";
        int end = text.startsWith(open) ? text.indexOf('"', open.length()) : -1;
        if (end <= open.length()) {
            throw new Bad(ln, id + ": a time annotation needs a quoted phrase");
        }
        String rest = text.substring(end + 1);
        if (!rest.isEmpty() && !rest.startsWith(" ")) {
            throw new Bad(ln, id + ": text after the phrase of a time annotation");
        }
        Map<String, String> k = keys(rest.isEmpty() ? new String[0] : rest.substring(1).split(" ", -1), 0, List.of("day", "at"), ln, id);
        return new TimeNote(message, text.substring(open.length(), end), dayOffset(required(k, "day", ln, id), ln, id), clock(k.get("at"), ln, id));
    }

    private static Annotation days(String[] t, int message, int ln, String id) throws Bad {
        Map<String, String> k = keys(t, 2, List.of("kind", "weekdays", "months"), ln, id);
        Set<DayOfWeek> weekdays = EnumSet.noneOf(DayOfWeek.class);
        for (String d : list(k.get("weekdays"), ln, id)) {
            weekdays.add(switch (d) {
                case "MON" -> DayOfWeek.MONDAY;
                case "TUE" -> DayOfWeek.TUESDAY;
                case "WED" -> DayOfWeek.WEDNESDAY;
                case "THU" -> DayOfWeek.THURSDAY;
                case "FRI" -> DayOfWeek.FRIDAY;
                case "SAT" -> DayOfWeek.SATURDAY;
                case "SUN" -> DayOfWeek.SUNDAY;
                default -> throw new Bad(ln, id + ": '" + clip(d) + "' is no weekday (MON to SUN)");
            });
        }
        Set<Month> months = EnumSet.noneOf(Month.class);
        for (String m : list(k.get("months"), ln, id)) {
            int n = integer(m, ln, id, "month");
            if (n < 1 || n > 12) {
                throw new Bad(ln, id + ": month " + n + " is outside 1 to 12");
            }
            months.add(Month.of(n));
        }
        Set<DayKind> kinds = EnumSet.noneOf(DayKind.class);
        for (String d : list(required(k, "kind", ln, id), ln, id)) {
            kinds.add(value(DayKind.class, d, ln, id));
        }
        return new DayNote(message, kinds, weekdays, months);
    }

    private static Annotation presence(String[] t, int message, int ln, String id) throws Bad {
        if (t.length < 3) {
            throw new Bad(ln, id + ": a presence annotation needs a side");
        }
        Map<String, String> k = keys(t, 3, List.of("where", "day", "from", "until"), ln, id);
        return new PresenceNote(message, side(t[2], ln, id), place(required(k, "where", ln, id), ln, id),
                dayOffset(required(k, "day", ln, id), ln, id), clock(k.get("from"), ln, id), clock(k.get("until"), ln, id));
    }

    private static Annotation event(String[] t, int message, int ln, String id) throws Bad {
        if (t.length < 4) {
            throw new Bad(ln, id + ": an event annotation needs an id and a kind");
        }
        Map<String, String> k = keys(t, 4, List.of("who", "by", "where", "day", "at", "until", "leaves"), ln, id);
        List<String> who = new ArrayList<>();
        for (String w : list(k.get("who"), ln, id)) {
            who.add(sideOrRole(w, ln, id));
        }
        Set<Trace> leaves = EnumSet.noneOf(Trace.class);
        for (String l : list(k.get("leaves"), ln, id)) {
            leaves.add(switch (l) {
                case "CALL" -> Trace.CALL;
                case "PHOTO" -> Trace.PHOTO;
                case "PAYMENT" -> Trace.PAYMENT_SMS;
                case "APPOINTMENT" -> Trace.CALENDAR;
                case "PARCEL" -> Trace.PARCEL_SMS;
                default -> throw new Bad(ln, id + ": '" + clip(l) + "' is no trace of an event (CALL, PHOTO, PAYMENT, APPOINTMENT, PARCEL)");
            });
        }
        return new EventNote(message, noteId(t[2], ln, id), value(EventKind.class, t[3], ln, id), who,
                k.containsKey("by") ? side(k.get("by"), ln, id) : '\0', k.containsKey("where") ? place(k.get("where"), ln, id) : null,
                dayOffset(required(k, "day", ln, id), ln, id), clock(k.get("at"), ln, id), clock(k.get("until"), ln, id), leaves);
    }

    /** {@code @n entry <event> "<title>"}: the title is the rest of the line between the quotes. */
    private static Annotation entry(String text, String[] t, int message, int ln, String id) throws Bad {
        int from = text.indexOf('"') + 1;
        if (t.length < 4 || from < 1 || !text.endsWith("\"") || text.length() <= from + 1) {
            throw new Bad(ln, id + ": an entry annotation reads '@n entry <event> \"<title>\"'");
        }
        return new EntryNote(message, noteId(t[2], ln, id), text.substring(from, text.length() - 1));
    }

    private static Annotation role(String[] t, int message, int ln, String id) throws Bad {
        int eq = t.length == 3 ? t[2].indexOf('=') : -1;
        if (eq <= 0) {
            throw new Bad(ln, id + ": a role annotation reads '@n role NAME_OTHER=ROLE'");
        }
        Slot slot = value(Slot.class, t[2].substring(0, eq), ln, id);
        if (!slot.name().startsWith("NAME_")) {
            throw new Bad(ln, id + ": slot " + slot + " is no name, it has no role");
        }
        return new RoleNote(message, slot, value(Role.class, t[2].substring(eq + 1), ln, id));
    }

    private static Annotation change(String[] t, int message, int ln, String id) throws Bad {
        if (t.length < 3 || !Annotation.CHANGES.contains(t[2])) {
            throw new Bad(ln, id + ": a change annotation needs one of " + new TreeSet<>(Annotation.CHANGES));
        }
        Map<String, String> k = keys(t, 3, List.of("who"), ln, id);
        return new ChangeNote(message, t[2], sideOrRole(required(k, "who", ln, id), ln, id));
    }

    private static Annotation money(String[] t, int message, int ln, String id) throws Bad {
        Map<String, String> k = keys(t, 2, List.of("slot", "value", "from", "to"), ln, id);
        if (!"AMOUNT".equals(required(k, "slot", ln, id))) {
            throw new Bad(ln, id + ": a money annotation is for the slot AMOUNT");
        }
        String to = required(k, "to", ln, id);
        if (to.length() == 1) {
            side(to, ln, id);
        } else {
            value(SenderKind.class, to, ln, id);
        }
        return new MoneyNote(message, decimal(required(k, "value", ln, id), ln, id), side(required(k, "from", ln, id), ln, id), to);
    }

    /** One need a line: {@code fact=}, {@code boss=yes}, {@code child=}, {@code part= event=}, {@code weekday= day=}, {@code never=}. */
    private static Annotation needs(String[] t, int message, int ln, String id) throws Bad {
        int eq = t.length < 3 ? -1 : t[2].indexOf('=');
        if (eq <= 0) {
            throw new Bad(ln, id + ": a needs annotation reads '@n needs kind=value'");
        }
        String name = t[2].substring(0, eq);
        NeedNote.Kind kind = java.util.Arrays.stream(NeedNote.Kind.values())
                .filter(k -> k.name().toLowerCase(java.util.Locale.ROOT).equals(name)).findFirst()
                .orElseThrow(() -> new Bad(ln, id + ": '" + clip(name) + "' is no need"));
        String value = t[2].substring(eq + 1);
        Map<String, String> k = keys(t, 3, switch (kind) {
            case PART -> List.of("event");
            case WEEKDAY -> List.of("day");
            default -> List.of();
        }, ln, id);
        boolean known = switch (kind) {
            case FACT -> java.util.Arrays.stream(Fact.values()).anyMatch(f -> f.name().equals(value));
            case BOSS -> value.equals("yes");
            case CHILD -> value.matches("[0-9]|[1-5][0-9]|60");
            case PART -> Set.of("MORNING", "AFTERNOON", "EVENING", "NIGHT").contains(value);
            case WEEKDAY -> Set.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN").contains(value);
            case NEVER -> Set.of("SHOP_KIND", "FAITH", "MESSENGER", "INTRODUCTION").contains(value);
        };
        if (!known) {
            throw new Bad(ln, id + ": '" + clip(value) + "' is no value of needs " + name);
        }
        String event = kind == NeedNote.Kind.PART ? noteId(required(k, "event", ln, id), ln, id) : null;
        int offset = kind == NeedNote.Kind.WEEKDAY ? dayOffset(required(k, "day", ln, id), ln, id) : 0;
        return new NeedNote(message, kind, value, event, offset);
    }

    private static Annotation media(String[] t, int message, int ln, String id) throws Bad {
        if (t.length < 3) {
            throw new Bad(ln, id + ": a media annotation needs a kind");
        }
        Map<String, String> k = keys(t, 3, List.of("by", "event"), ln, id);
        MediaNote.Kind kind = value(MediaNote.Kind.class, t[2], ln, id);
        char by = side(required(k, "by", ln, id), ln, id);
        // a sticker or a link has an event only when the text says which one (ADR-370)
        String event = kind.needsEvent() || k.containsKey("event") ? noteId(required(k, "event", ln, id), ln, id) : null;
        return new MediaNote(message, kind, by, event);
    }

    /** The key=value tokens from {@code from} on; a key outside {@code allowed}, a key twice or a token without a value is an error. */
    private static Map<String, String> keys(String[] t, int from, List<String> allowed, int ln, String id) throws Bad {
        Map<String, String> m = new HashMap<>();
        for (int i = from; i < t.length; i++) {
            int eq = t[i].indexOf('=');
            if (eq <= 0 || eq == t[i].length() - 1) {
                throw new Bad(ln, id + ": '" + clip(t[i]) + "' is not key=value");
            }
            String key = t[i].substring(0, eq);
            if (!allowed.contains(key)) {
                throw new Bad(ln, id + ": unknown key '" + clip(key) + "' in an annotation");
            }
            if (m.put(key, t[i].substring(eq + 1)) != null) {
                throw new Bad(ln, id + ": annotation key '" + key + "' twice");
            }
        }
        return m;
    }

    private static String required(Map<String, String> k, String key, int ln, String id) throws Bad {
        String v = k.get(key);
        if (v == null) {
            throw new Bad(ln, id + ": an annotation lacks '" + key + "'");
        }
        return v;
    }

    /** The comma-separated entries of a value; none for an absent value, an error for an empty entry. */
    private static List<String> list(String v, int ln, String id) throws Bad {
        if (v == null) {
            return List.of();
        }
        String[] parts = v.split(",", -1);
        for (String p : parts) {
            if (p.isEmpty()) {
                throw new Bad(ln, id + ": an empty entry in '" + clip(v) + "'");
            }
        }
        return List.of(parts);
    }

    private static int integer(String s, int ln, String id, String what) throws Bad {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new Bad(ln, id + ": '" + clip(s) + "' is no " + what);
        }
    }

    private static int dayOffset(String s, int ln, String id) throws Bad {
        int d = integer(s, ln, id, "day offset");
        if (d < -MAX_DAY_OFFSET || d > MAX_DAY_OFFSET) { // not Math.abs: abs(Integer.MIN_VALUE) is negative
            throw new Bad(ln, id + ": day offset " + d + " is outside -" + MAX_DAY_OFFSET + " to +" + MAX_DAY_OFFSET);
        }
        return d;
    }

    /** {@code HH:MM}, or null for an absent value. */
    private static LocalTime clock(String s, int ln, String id) throws Bad {
        if (s == null) {
            return null;
        }
        if (s.length() != 5 || s.charAt(2) != ':' || !digits(s.substring(0, 2)) || !digits(s.substring(3))) {
            throw new Bad(ln, id + ": '" + clip(s) + "' is not a time HH:MM");
        }
        int hour = Integer.parseInt(s.substring(0, 2));
        int minute = Integer.parseInt(s.substring(3));
        if (hour > 23 || minute > 59) {
            throw new Bad(ln, id + ": time " + s + " is outside the day");
        }
        return LocalTime.of(hour, minute);
    }

    private static boolean digits(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    /** A decimal of at most nine integer digits and two fraction digits. */
    private static String decimal(String s, int ln, String id) throws Bad {
        int dot = s.indexOf('.');
        String whole = dot < 0 ? s : s.substring(0, dot);
        String fraction = dot < 0 ? "0" : s.substring(dot + 1);
        if (!digits(whole) || whole.length() > 9 || !digits(fraction) || fraction.length() > 2) {
            throw new Bad(ln, id + ": '" + clip(s) + "' is not an amount (digits, at most two after the point)");
        }
        return s;
    }

    private static char side(String s, int ln, String id) throws Bad {
        if (s.length() != 1 || s.charAt(0) < 'A' || s.charAt(0) > 'Z') {
            throw new Bad(ln, id + ": '" + clip(s) + "' is no side letter");
        }
        return s.charAt(0);
    }

    private static String sideOrRole(String s, int ln, String id) throws Bad {
        if (s.length() == 1) {
            return String.valueOf(side(s, ln, id));
        }
        return value(Role.class, s, ln, id).name();
    }

    private static String place(String s, int ln, String id) throws Bad {
        if (!Annotation.PLACES.contains(s)) {
            throw new Bad(ln, id + ": '" + clip(s) + "' is no place " + new TreeSet<>(Annotation.PLACES));
        }
        return s;
    }

    /** An event id: 1 to 12 characters of a to z and 0 to 9. */
    private static String noteId(String s, int ln, String id) throws Bad {
        boolean ok = !s.isEmpty() && s.length() <= 12;
        for (int i = 0; ok && i < s.length(); i++) {
            char c = s.charAt(i);
            ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
        }
        if (!ok) {
            throw new Bad(ln, id + ": '" + clip(s) + "' is no event id (1 to 12 of a-z and 0-9)");
        }
        return s;
    }


    private static PoolMessage message(Line line, String id) throws Bad {
        String[] p = line.text().split(" ", 4);
        if (p.length < 4 || p[3].isEmpty()) {
            throw new Bad(line.number(), id + ": message without day, time, side and text");
        }
        try {
            int day = Integer.parseInt(p[0]);
            String[] hm = p[1].split(":");
            if (hm.length != 2 || hm[0].length() != 2 || hm[1].length() != 2) {
                throw new NumberFormatException("time is not HH:MM");
            }
            int hour = Integer.parseInt(hm[0]);
            int minute = Integer.parseInt(hm[1]);
            if (hour > 23 || minute > 59 || hour < 0 || minute < 0) {
                throw new NumberFormatException("time " + p[1] + " outside the day");
            }
            if (p[2].length() != 1) {
                throw new NumberFormatException("side '" + p[2] + "' is not one letter");
            }
            return new PoolMessage(day, hour * 60 + minute, p[2].charAt(0), p[3]);
        } catch (NumberFormatException e) {
            throw new Bad(line.number(), id + ": " + e.getMessage());
        }
    }

    private static AgeBand band(String s, int h, String id) throws Bad {
        String[] ends = s.split("-", -1);
        try {
            if (ends.length > 2) {
                throw new NumberFormatException("more than two numbers");
            }
            return new AgeBand(Integer.parseInt(ends[0]), Integer.parseInt(ends[ends.length == 2 ? 1 : 0]));
        } catch (RuntimeException e) {
            throw new Bad(h, id + ": age band '" + s + "'");
        }
    }

    private static <E extends Enum<E>> E value(Class<E> type, String name, int h, String id) throws Bad {
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException e) {
            throw new Bad(h, id + ": '" + name + "' is no " + type.getSimpleName());
        }
    }
}
