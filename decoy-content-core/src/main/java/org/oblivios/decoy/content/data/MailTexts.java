// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Sender;
import org.oblivios.decoy.content.country.SenderKind;

/**
 * The mail a company sends, from {@code text/<tag>/mail.properties}. A key is {@code <company>.<what>.<n>.<part>}, the
 * spaces of the company written as {@code _}, {@code n} the number of a variant from 1 without a gap, and {@code part}
 * {@code subject}, {@code body}, {@code origin} (published, or a template written from the company's published facts)
 * or {@code ref} (the form of the {@code {ref}} slot, {@code #} a digit). {@code {name}} is the given name of the
 * persona. A bank's text, a government's and any text with a code is the published one or there is none (ADR-341); no
 * kind of mail fits a bank or a government, so the file holds none of theirs. A country without the file has no
 * text, and then no event leaves a mail.
 */
public final class MailTexts {
    public enum What { ORDER, BOOKING, DELIVERY, NEWSLETTER }

    /** {@code ref} is the form of the slot, empty for a text without one. */
    public record Template(String subject, String body, String ref) {
        /** The subject and the body with the slots filled, the reference from the stream given. */
        public Filled fill(String name, RandomGenerator refDigits) {
            StringBuilder digits = new StringBuilder();
            ref.chars().forEach(c -> digits.append(c == '#' ? Character.forDigit(refDigits.nextInt(10), 10) : (char) c));
            return new Filled(slots(subject, name, digits), slots(body, name, digits));
        }

        private static String slots(String text, String name, CharSequence ref) {
            return text.replace("{name}", name).replace("{ref}", ref);
        }
    }

    public record Filled(String subject, String body) {}

    private static final String DIR = "/org/oblivios/decoy/content/data/text/";
    private static final List<String> PARTS = List.of("subject", "body", "origin", "ref");
    private static final Pattern MARKUP = Pattern.compile("[{}<>]|&#?\\w+;");
    private static final Pattern LITERAL_CODE = Pattern.compile("(?<!\\d)\\d{6}(?!\\d)");

    private final Map<String, List<Template>> templates;

    private MailTexts(Map<String, List<Template>> templates) {
        this.templates = Map.copyOf(templates);
    }

    public static MailTexts of(CountryPack pack, String language) {
        String path = DIR + language + "/mail.properties";
        Properties p = new Properties();
        try (InputStream in = MailTexts.class.getResourceAsStream(path)) {
            if (in != null) {
                try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    p.load(r);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + path, e);
        }
        return read(pack, p);
    }

    /** Throws {@link IllegalStateException} for a file that breaks the form or the rule of ADR-341. */
    public static MailTexts read(CountryPack pack, Properties p) {
        Map<String, Sender> senders = new HashMap<>();
        for (SenderKind kind : SenderKind.values()) {
            pack.senders(kind).forEach(s -> senders.put(s.name().replace(' ', '_'), s));
        }
        // sender, kind and number to the parts of one text
        Map<String, Map<String, String>> parts = new TreeMap<>();
        for (String key : p.stringPropertyNames()) {
            String[] part = key.split("\\.");
            check(part.length == 4 && PARTS.contains(part[3]), key, "the key is company.kind.number.part");
            Sender sender = senders.get(part[0]);
            What what = Arrays.stream(What.values()).filter(w -> w.name().toLowerCase(Locale.ROOT).equals(part[1])).findFirst().orElse(null);
            check(sender != null && what != null, key, "names no sender of the pack or no kind of mail");
            check(fits(what, sender.kind()), key, "this sender has no such mail");
            check(part[2].matches("[1-9]\\d{0,2}"), key, "the number of a variant starts at 1");
            parts.computeIfAbsent(part[0] + "." + part[1] + "." + part[2], k -> new HashMap<>()).put(part[3], p.getProperty(key));
        }
        Map<String, List<Template>> out = new TreeMap<>();
        for (Map.Entry<String, Map<String, String>> entry : parts.entrySet()) {
            String[] id = entry.getKey().split("\\.");
            String where = entry.getKey();
            Map<String, String> has = entry.getValue();
            check(has.containsKey("subject") && has.containsKey("body") && has.containsKey("origin"), where,
                    "a text has a subject, a body and an origin");
            String subject = has.get("subject");
            String body = has.get("body");
            String origin = has.get("origin");
            String ref = has.getOrDefault("ref", "");
            check(origin.equals("published") || origin.equals("template"), where, "the origin is published or template");
            boolean code = LITERAL_CODE.matcher(subject).find() || LITERAL_CODE.matcher(body).find();
            check(!code || origin.equals("published"), where, "only a published text may hold a code");
            boolean slot = subject.contains("{ref}") || body.contains("{ref}");
            check(slot == !ref.isEmpty() && (ref.isEmpty() || ref.contains("#")), where,
                    "the slot {ref} and its form, with a # for each digit, come together");
            String rest = (subject + "\n" + body).replace("{ref}", "").replace("{name}", "");
            check(!subject.isBlank() && !body.isBlank() && !MARKUP.matcher(rest).find(), where,
                    "the text is empty, or holds markup or an unknown slot");
            out.computeIfAbsent(id[0] + "." + id[1], k -> new ArrayList<>()).add(new Template(subject, body, ref));
        }
        // the variants of a company and kind are numbered from 1 without a gap, so one is not lost to a typo
        for (String where : parts.keySet()) {
            String[] id = where.split("\\.");
            int n = Integer.parseInt(id[2]);
            for (int below = 1; below < n; below++) {
                check(parts.containsKey(id[0] + "." + id[1] + "." + below), where, "the numbers of a kind run from 1 without a gap");
            }
        }
        return new MailTexts(out);
    }

    /** The variants of a company's mail of this kind, none where the file holds none. */
    public List<Template> texts(String company, What what) {
        return templates.getOrDefault(company.replace(' ', '_') + "." + what.name().toLowerCase(Locale.ROOT), List.of());
    }

    private static boolean fits(What what, SenderKind kind) {
        return switch (what) {
            case ORDER, NEWSLETTER -> kind == SenderKind.SHOP;
            case BOOKING -> kind == SenderKind.TRANSPORT;
            case DELIVERY -> kind == SenderKind.PARCEL;
        };
    }

    private static void check(boolean holds, String key, String why) {
        if (!holds) {
            throw new IllegalStateException("mail texts: " + key + ": " + why);
        }
    }
}
