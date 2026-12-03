// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.pool.PoolSchema;

/**
 * Reads a bundle file, format version 1 (UTF-8):
 *
 * <pre>
 * #format 1
 * #bundle id=&lt;id&gt; lang=&lt;tag&gt; gender=&lt;FEMALE|MALE&gt; age=&lt;from&gt;-&lt;to&gt; requires=&lt;FACT,...|-&gt;
 * &lt;KIND&gt; [presumes=&lt;FACT,...&gt;] &lt;text&gt;
 * </pre>
 *
 * {@code \n} in a text is a line break; an empty line ends a bundle. A byte-order mark and CRLF line ends are
 * accepted. The file is input from a model: a bundle with any fault is skipped whole and gives one error that starts
 * with its line, and the rest is read. A file without the format line gives nothing.
 */
public final class BundleReader {
    public static final int MAX_CHARS = 1000;
    public static final int MAX_LINES = 300;
    private static final String FORMAT = "#format 1";
    private static final Pattern HEADER = Pattern.compile(
            "#bundle id=([a-z0-9-]{1,32}) lang=([a-z]{2,3}) gender=(FEMALE|MALE) age=(\\d{1,3})-(\\d{1,3})"
                    + " requires=([A-Z_,]+|-)");
    private static final Pattern LINE = Pattern.compile("([A-Z_]+) (?:\\[presumes=([A-Z_,]*)\\] )?(.+)");

    private final List<Bundle> bundles = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();
    private final Set<String> ids = new HashSet<>();
    // the bundle being read; head is null between bundles, bad once it has a fault
    private Matcher head;
    private Set<Fact> requires;
    private final List<BundleLine> lines = new ArrayList<>();
    private boolean bad;
    private int headLine;

    private BundleReader() {}

    public static BundleRead read(Reader in) {
        BundleReader reader = new BundleReader();
        try (BufferedReader r = new BufferedReader(in)) {
            String text = r.readLine();
            if (text == null || !text.replace("﻿", "").strip().equals(FORMAT)) {
                return new BundleRead(List.of(), List.of("line 1: not a bundle file: the first line is '" + FORMAT + "'"));
            }
            for (int number = 2; (text = r.readLine()) != null; number++) {
                reader.take(text, number);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        reader.end();
        return new BundleRead(reader.bundles, reader.errors);
    }

    private void take(String text, int number) {
        if (text.isBlank()) {
            end();
        } else if (text.startsWith("#bundle")) {
            end();
            headLine = number;
            header(text.stripTrailing(), number);
        } else if (head == null && !bad) {
            fault(number, "text outside a bundle");
        } else if (!bad) {
            line(text, number);
        }
    }

    private void header(String text, int number) {
        Matcher m = HEADER.matcher(text);
        if (!m.matches()) {
            fault(number,
                    "header is not '#bundle id=<id> lang=<tag> gender=<FEMALE|MALE> age=<from>-<to> requires=<FACT,...|->'");
            return;
        }
        head = m;
        if (Integer.parseInt(m.group(4)) > Integer.parseInt(m.group(5))) {
            fault(number, "age band " + m.group(4) + "-" + m.group(5) + " ends before it starts");
        } else if (!ids.add(m.group(1))) {
            fault(number, "id " + m.group(1) + " used twice");
        } else {
            requires = facts(m.group(6).equals("-") ? "" : m.group(6), number);
        }
    }

    private void line(String text, int number) {
        // room for a kind and a tag of every fact; the text itself is measured below
        if (text.length() > 2 * MAX_CHARS) {
            fault(number, "line longer than a line of a bundle may be");
            return;
        }
        Matcher m = LINE.matcher(text);
        if (!m.matches()) {
            fault(number, "not '<KIND> [presumes=<FACT,...>] <text>'");
            return;
        }
        BundleKind kind;
        try {
            kind = BundleKind.valueOf(m.group(1));
        } catch (IllegalArgumentException e) {
            fault(number, "'" + m.group(1) + "' is no kind");
            return;
        }
        Set<Fact> presumes = facts(m.group(2) == null ? "" : m.group(2), number);
        if (bad) {
            return;
        }
        String shown = m.group(3).replace("\\n", "\n");
        if (m.group(3).length() > MAX_CHARS) {
            fault(number, "a text of more than " + MAX_CHARS + " characters");
        } else if (shown.isBlank()) {
            fault(number, "a text of blanks only");
        } else if (PoolSchema.hidden(shown)) {
            fault(number, "a control character or a mark of text direction");
        } else if (lines.size() == MAX_LINES) {
            fault(number, "more than " + MAX_LINES + " lines");
        } else {
            lines.add(new BundleLine(kind, shown, presumes));
        }
    }

    private Set<Fact> facts(String names, int number) {
        Set<Fact> out = EnumSet.noneOf(Fact.class);
        if (!names.isEmpty()) {
            for (String name : names.split(",", -1)) {
                try {
                    out.add(Fact.valueOf(name));
                } catch (IllegalArgumentException e) {
                    fault(number, "'" + name + "' is no fact");
                    break;
                }
            }
        }
        return out;
    }

    private void fault(int number, String why) {
        errors.add("line " + number + ": " + why);
        bad = true;
    }

    private void end() {
        if (head != null && !bad) {
            if (lines.isEmpty()) {
                fault(headLine, "bundle " + head.group(1) + " holds no line");
            } else {
                bundles.add(new Bundle(head.group(1), head.group(2), Gender.valueOf(head.group(3)),
                        Integer.parseInt(head.group(4)), Integer.parseInt(head.group(5)), requires, lines));
            }
        }
        head = null;
        bad = false;
        lines.clear();
    }
}
