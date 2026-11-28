// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeSet;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Sender;
import org.oblivios.decoy.content.country.SenderKind;

/**
 * The SMS a company sends, one text per company and kind of cause, from {@code text/<tag>/service.properties}. A key is
 * {@code <company>.<what>}, spaces of the company written as {@code _}; {@code .origin} says whether the company
 * published the text or a template was written from its published facts, and {@code .ref} or {@code .code} is the form
 * of that slot, {@code #} a digit. A bank's text, a government's and any text with a code is the published one or
 * there is none (ADR-341). A country without the file has no text, and then no event leaves a message.
 */
public final class ServiceTexts {
    public enum What { PARCEL, CODE, PAYMENT, ROAMING }

    /** {@code ref} and {@code code} are the forms of the slots, empty for a slot the text does not hold. */
    public record Template(String text, String ref, String code) {
        /** The text with each slot filled in its form, from a stream of its own. */
        public String fill(RandomGenerator refDigits, RandomGenerator codeDigits) {
            return text.replace("{ref}", digits(ref, refDigits)).replace("{code}", digits(code, codeDigits));
        }

        private static String digits(String form, RandomGenerator r) {
            StringBuilder out = new StringBuilder();
            form.chars().forEach(c -> out.append(c == '#' ? Character.forDigit(r.nextInt(10), 10) : (char) c));
            return out.toString();
        }
    }

    private static final String DIR = "/org/oblivios/decoy/content/data/text/";
    private static final List<String> SLOTS = List.of("ref", "code");
    private static final Pattern MARKUP = Pattern.compile("[{}<>]|&#?\\w+;");
    private static final Pattern LITERAL_CODE = Pattern.compile("(?<!\\d)\\d{6}(?!\\d)");

    private final Map<String, Template> templates;

    private ServiceTexts(Map<String, Template> templates) {
        this.templates = Map.copyOf(templates);
    }

    public static ServiceTexts of(CountryPack pack, String language) {
        String path = DIR + language + "/service.properties";
        Properties p = new Properties();
        try (InputStream in = ServiceTexts.class.getResourceAsStream(path)) {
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
    public static ServiceTexts read(CountryPack pack, Properties p) {
        Map<String, Sender> senders = new HashMap<>();
        for (SenderKind kind : SenderKind.values()) {
            pack.senders(kind).forEach(s -> senders.put(s.name().replace(' ', '_'), s));
        }
        Map<String, Template> out = new HashMap<>();
        TreeSet<String> unread = new TreeSet<>(p.stringPropertyNames());
        for (String key : p.stringPropertyNames()) {
            String[] part = key.split("\\.");
            if (part.length != 2) {
                continue;
            }
            Sender sender = senders.get(part[0]);
            What what = Arrays.stream(What.values()).filter(w -> w.name().toLowerCase(Locale.ROOT).equals(part[1]))
                    .findFirst().orElse(null);
            check(sender != null && what != null, key, "names no sender of the pack or no kind of cause");
            check(fits(what, sender.kind()), key, "this sender has no such message");
            String text = p.getProperty(key);
            String origin = p.getProperty(key + ".origin", "");
            check(origin.equals("published") || origin.equals("template"), key, "the origin is published or template");
            boolean published = sender.kind() == SenderKind.BANK || sender.kind() == SenderKind.GOVERNMENT
                    || what == What.CODE || text.contains("{code}") || LITERAL_CODE.matcher(text).find();
            check(!published || origin.equals("published"), key, "only a published text may be used here");
            String rest = text;
            Map<String, String> forms = new HashMap<>();
            for (String slot : SLOTS) {
                String form = p.getProperty(key + "." + slot, "");
                check(text.contains("{" + slot + "}") == !form.isEmpty() && (form.isEmpty() || form.contains("#")), key,
                        "a slot and its form, with a # for each digit, come together: " + slot);
                forms.put(slot, form);
                rest = rest.replace("{" + slot + "}", "");
                unread.remove(key + "." + slot);
            }
            check(!text.isBlank() && !MARKUP.matcher(rest).find(), key, "the text is empty, or holds markup or an unknown slot");
            unread.remove(key);
            unread.remove(key + ".origin");
            out.put(sender.name() + "." + what, new Template(text, forms.get("ref"), forms.get("code")));
        }
        check(unread.isEmpty(), String.valueOf(unread), "belongs to no text");
        return new ServiceTexts(out);
    }

    public Optional<Template> text(String company, What what) {
        return Optional.ofNullable(templates.get(company + "." + what));
    }

    private static boolean fits(What what, SenderKind kind) {
        return switch (what) {
            case PARCEL -> kind == SenderKind.PARCEL;
            case PAYMENT -> kind == SenderKind.BANK;
            case ROAMING -> kind == SenderKind.OPERATOR;
            case CODE -> true;
        };
    }

    private static void check(boolean holds, String key, String why) {
        if (!holds) {
            throw new IllegalStateException("service texts: " + key + ": " + why);
        }
    }
}
