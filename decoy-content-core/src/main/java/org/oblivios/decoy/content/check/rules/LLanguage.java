// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.surface.Alarm;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;
import org.oblivios.decoy.content.surface.Note;
import org.oblivios.decoy.content.surface.SmsThread;

/**
 * {@code L-LANGUAGE}: a document name, calendar title or description, alarm label, note or personal message in a
 * language the persona lacks, detected by stop words unique to another language pack ({@code stopwords.properties}),
 * outside what a sender of the country writes. At least {@value #MIN_FOREIGN_HITS} foreign-only stop words and strictly
 * more foreign-only than own-language stop words are required {@code [assumption]} so a single loanword or short
 * two-letter token ("we", "do") does not trigger a false positive.
 */
public final class LLanguage implements ExaminerRule {
    static final int MIN_FOREIGN_HITS = 2;
    private static final Pattern WORD = Pattern.compile("\\p{L}+");

    @Override
    public String id() {
        return "L-LANGUAGE";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        Set<String> allowed = allowedLanguages(persona);
        Set<String> available = LanguagePack.available();
        List<String> foreign = available.stream().filter(t -> !allowed.contains(t)).sorted().toList();
        if (foreign.isEmpty()) {
            return;
        }
        Set<String> ownStop = new HashSet<>();
        for (String tag : allowed) {
            if (available.contains(tag)) {
                LanguagePack.of(tag).list("stopwords").forEach(w -> ownStop.add(w.toLowerCase(Locale.ROOT)));
            }
        }
        Set<String> allForeign = new HashSet<>();
        Map<String, Set<String>> foreignUnique = new HashMap<>();
        for (String tag : foreign) {
            Set<String> words = new HashSet<>();
            for (String w : LanguagePack.of(tag).list("stopwords")) {
                String lower = w.toLowerCase(Locale.ROOT);
                allForeign.add(lower);
                if (!ownStop.contains(lower)) {
                    words.add(lower);
                }
            }
            foreignUnique.put(tag, words);
        }
        Set<String> ownUnique = new HashSet<>(ownStop);
        ownUnique.removeAll(allForeign);

        String fallbackDownload = LanguagePack.of(persona.language()).has("file.download.fallback")
                ? LanguagePack.of(persona.language()).text("file.download.fallback").toLowerCase(Locale.ROOT) : "";

        List<String> texts = new ArrayList<>();
        for (MediaItem item : v.media().items()) {
            if (item.kind() == MediaKind.DOCUMENT || item.kind() == MediaKind.DOWNLOAD) {
                String base = stripExtension(item.name());
                if (!isBrowserFallback(base, fallbackDownload)) {
                    texts.add(base);
                }
            }
        }
        for (CalEvent e : v.calendar().events()) {
            texts.add(e.title());
            if (!e.description().isEmpty()) {
                texts.add(e.description());
            }
        }
        for (Alarm a : v.calendar().alarms()) {
            texts.add(a.label());
        }
        for (Note n : v.calendar().notes()) {
            texts.add(n.text());
        }
        for (SmsThread t : v.people().threads()) {
            if (t.senderKind() == null) {
                t.messages().forEach(m -> texts.add(m.body()));
            }
        }

        for (String text : texts) {
            if (text == null || text.isBlank()) {
                continue;
            }
            String detected = detectForeign(text, ownUnique, foreignUnique);
            if (detected != null) {
                out.add(new Violation(id(), "text in " + detected + " (persona lacks it): " + Checks.shown(text)));
            }
        }
    }

    private static Set<String> allowedLanguages(Persona persona) {
        Set<String> out = new HashSet<>();
        addLang(out, persona.language());
        for (String tag : persona.languages()) {
            addLang(out, tag);
        }
        addLang(out, persona.mixLanguage());
        return out;
    }

    private static void addLang(Set<String> into, String tag) {
        if (tag != null && !tag.isBlank()) {
            String lang = Locale.forLanguageTag(tag.trim()).getLanguage();
            if (!lang.isEmpty()) {
                into.add(lang);
            }
        }
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static boolean isBrowserFallback(String base, String fallback) {
        if (fallback.isEmpty()) {
            return false;
        }
        String lower = base.toLowerCase(Locale.ROOT);
        return lower.equals(fallback) || lower.matches(Pattern.quote(fallback) + " \\(\\d+\\)");
    }

    private static String detectForeign(String text, Set<String> ownUnique, Map<String, Set<String>> foreignUnique) {
        Set<String> tokens = new HashSet<>();
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            tokens.add(m.group().toLowerCase(Locale.ROOT));
        }
        if (tokens.size() < MIN_FOREIGN_HITS) {
            return null;
        }
        int ownHits = 0;
        for (String tok : tokens) {
            if (ownUnique.contains(tok)) {
                ownHits++;
            }
        }
        for (Map.Entry<String, Set<String>> e : foreignUnique.entrySet()) {
            int hits = 0;
            for (String tok : tokens) {
                if (e.getValue().contains(tok)) {
                    hits++;
                }
            }
            if (hits >= MIN_FOREIGN_HITS && hits > ownHits) {
                return e.getKey();
            }
        }
        return null;
    }
}
