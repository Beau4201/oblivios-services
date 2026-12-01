// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.style.StyleBook;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.world.Habits;
import org.oblivios.decoy.content.world.World;

/**
 * The settings as a view of the story. The platform's own values are read from {@link DeviceFacts}: the device name
 * (the persona renames it only by the habit, and only where a language has a form for it), the ringtone (mostly the
 * default) and the keyboard layout of each of the persona's languages. Do Not Disturb follows the persona's sleeping
 * times and only the habit. Learned words (the personal dictionary) come from the persona's own outgoing messages: the
 * names of its people and places that it typed, and, for a persona that does not write formally, the short words it
 * typed often.
 */
public final class DeviceSurface {
    private static final Pattern WORD = Pattern.compile("\\p{L}+");
    /** The kin words of the sources, as the text files name them. */
    private static final List<String> KIN = List.of("kin.PARENT.FEMALE", "kin.PARENT.MALE", "kin.GRANDPARENT.FEMALE",
            "kin.GRANDPARENT.MALE");
    private static final String RENAMED = "device.name.renamed";

    private DeviceSurface() {}

    public static DevicePlan generate(Persona persona, World world, Chronicle chronicle, People people, StyleBook styles,
            DeviceFacts facts, Spreads spreads, Draws draws) {
        LanguagePack lang = LanguagePack.of(persona.language());
        // shortcut: no language has a read form for a renamed phone, so the platform's name stands; upgrade when one is read
        return generate(persona, world, chronicle, people, styles, facts, spreads, lang.has(RENAMED)
                ? Optional.of(lang.format(RENAMED, Map.of("name", world.self().given()))) : Optional.empty(), draws);
    }

    /** As above, with the name of a renamed phone given, or empty where the language has no form for one. */
    static DevicePlan generate(Persona persona, World world, Chronicle chronicle, People people, StyleBook styles,
            DeviceFacts facts, Spreads spreads, Optional<String> renamed, Draws draws) {
        Habits habits = world.habits();
        String name = habits.renamesDevice() ? renamed.orElse(facts.defaultDeviceName()) : facts.defaultDeviceName();

        List<String> layouts = new ArrayList<>();
        for (String tag : persona.languages()) {
            layout(facts, tag).ifPresent(layouts::add);
        }

        RandomGenerator r = draws.stream("device.ringtone");
        String ringtone = facts.ringtones().isEmpty() || r.nextInt(100) < spreads.value("device.ringtone.default.percent")
                ? facts.defaultRingtone() : facts.ringtones().get(r.nextInt(facts.ringtones().size()));

        LocalTime from = habits.dnd() ? chronicle.routine().sleepWorkday() : null;
        LocalTime to = habits.dnd() ? chronicle.routine().wakeWorkday() : null;

        Map<String, String> accessibility = new LinkedHashMap<>();
        if (habits.fontScale() != 1.0) {
            accessibility.put("font_scale", Double.toString(habits.fontScale()));
        }
        return new DevicePlan(name, persona.languages(), layouts, learned(persona, world, people, styles, spreads),
                ringtone, from, to, accessibility, "off", Origin.world(world.self().id()));
    }

    private static Optional<String> layout(DeviceFacts facts, String tag) {
        String exact = facts.keyboardLayouts().get(tag);
        if (exact != null) {
            return Optional.of(exact);
        }
        return facts.keyboardLayouts().entrySet().stream().filter(e -> e.getKey().startsWith(tag + "-"))
                .map(Map.Entry::getValue).sorted().findFirst();
    }

    private static List<String> learned(Persona persona, World world, People people, StyleBook styles, Spreads spreads) {
        LanguagePack lang = LanguagePack.of(persona.language());
        Set<String> names = new HashSet<>();
        world.people().forEach(p -> add(names, p.given()));
        // a contact's first word is its given name; the later words may be particles ("de", "van") of the main dictionary
        people.contacts().forEach(c -> WORD.matcher(c.label()).results().findFirst().ifPresent(m -> names.add(lower(m.group()))));
        world.places().forEach(p -> WORD.matcher(p.name()).results().filter(m -> m.group().length() > 2)
                .forEach(m -> names.add(lower(m.group()))));
        Set<String> common = new HashSet<>();
        if (lang.has("stopwords")) {
            lang.list("stopwords").forEach(w -> common.add(lower(w)));
        }
        KIN.stream().filter(lang::has).forEach(k -> lang.list(k).forEach(w -> common.add(lower(w))));
        names.removeAll(common);

        // each word as typed, by how often: the most typed spelling stands for it
        Map<String, Map<String, Integer>> typed = new HashMap<>();
        for (SmsThread t : people.threads()) {
            for (SmsMessage m : t.messages()) {
                if (!m.incoming() && m.body() != null) {
                    WORD.matcher(m.body()).results().forEach(w -> typed.computeIfAbsent(lower(w.group()), k -> new HashMap<>())
                            .merge(w.group(), 1, Integer::sum));
                }
            }
        }
        boolean informal = styles.persona().register() != Register.FORMAL;
        int minCount = (int) spreads.value("device.learned.minCount");
        int shortest = (int) spreads.value("device.learned.abbreviationLength");
        List<Map.Entry<String, Integer>> kept = new ArrayList<>();
        for (Map.Entry<String, Map<String, Integer>> e : typed.entrySet()) {
            int count = e.getValue().values().stream().mapToInt(Integer::intValue).sum();
            boolean name = names.contains(e.getKey());
            // shortcut: a short word typed often stands for an abbreviation; no word list says which are in the main dictionary
            boolean abbreviation = informal && count >= minCount && e.getKey().length() <= shortest
                    && !common.contains(e.getKey()) && !name;
            if (name || abbreviation) {
                String spelling = e.getValue().entrySet().stream()
                        .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey())).get().getKey();
                kept.add(Map.entry(spelling, name ? count + minCount : count));
            }
        }
        kept.sort(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        return kept.stream().limit((long) spreads.value("device.learned.max")).map(Map.Entry::getKey).toList();
    }

    private static void add(Set<String> into, String given) {
        if (given != null && !given.isBlank()) {
            into.add(lower(given));
        }
    }

    private static String lower(String word) {
        return word.toLowerCase(Locale.ROOT);
    }
}
