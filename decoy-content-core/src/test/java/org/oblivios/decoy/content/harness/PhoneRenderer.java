// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.harness;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.harness.PlanHarness.Config;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.pool.PoolRead;
import org.oblivios.decoy.content.surface.SmsThread;

/**
 * A phone as a parser lists it, for the hostile reading (plan Task 29): the setup answers, then store by store the items
 * of the views, one line each. What the examiner may read is the phone: an item's {@link Origin} says where a fact came
 * from, which is the story, so it is left out, and so is every drawn answer of the persona. The records are written
 * as they are, component by component, so a record that gains a field shows it without a change here; a value that
 * is {@code null} or empty is left out, and a line break inside a value is written {@code \n}, so an item stays one line.
 */
public final class PhoneRenderer {
    /** The stores, in the order the rendering lists them. */
    public static final List<String> STORES = List.of("Contacts", "Call log", "Voicemail", "Messages", "Calendar", "Alarms", "Notes",
            "Gallery", "Mail", "Browser history", "Cookies", "Bookmarks", "Vault", "Wi-Fi networks", "Bluetooth pairings", "Device",
            "Apps", "App usage", "Notifications", "Blocked numbers", "Open tabs", "Last used");

    /** A store of this many items or more names the values that are the same on all of them once. */
    static final int SAME_FROM = 3;
    /** The items of a summarised store that are written out, at each end. */
    static final int EDGE = 20;
    /** The files of {@link #main} summarise a store of more than this many items, unless {@code --above} says otherwise. */
    static final int ABOVE = 300;

    private PhoneRenderer() {}

    public static String render(PhoneViews v, PersonaProfile answers) {
        return render(v, answers, 0);
    }

    /**
     * As above, but a store of more than {@code above} items (0: none) writes out only its first and last {@link #EDGE} and
     * counts all of them by month and by hour of the day, in the zone of the setup answers: a phone of 4,000 photos and
     * 3,700 calls is 1.5 MB, more than a reader takes in one call, and the counts hold the tells of rhythm and volume.
     */
    public static String render(PhoneViews v, PersonaProfile answers, int above) {
        ZoneId zone = answers.inputs().zone();
        StringBuilder out = new StringBuilder("# Setup answers\n");
        for (String field : fields(answers, Set.of())) {
            out.append(field.replaceFirst("=", ": ")).append('\n');
        }
        if (v.simNumber() != null && !v.simNumber().isBlank()) {
            out.append("simNumber: ").append(v.simNumber()).append('\n');
        }
        out.append("\n# Phone\n");
        store(out, "Contacts", v.people().contacts(), above, zone);
        store(out, "Call log", v.people().calls(), above, zone);
        store(out, "Voicemail", v.people().voicemails(), above, zone);
        store(out, "Messages", messages(v.people().threads()), above, zone);
        store(out, "Calendar", v.calendar().events(), above, zone);
        store(out, "Alarms", v.calendar().alarms(), above, zone);
        store(out, "Notes", v.calendar().notes(), above, zone);
        store(out, "Gallery", v.media().items(), above, zone);
        store(out, "Mail", v.mail().messages(), above, zone);
        store(out, "Browser history", v.browser().history(), above, zone);
        store(out, "Cookies", v.browser().cookies(), above, zone);
        store(out, "Bookmarks", v.browser().bookmarks(), above, zone);
        store(out, "Vault", v.vault().entries(), above, zone);
        store(out, "Wi-Fi networks", v.network().wifi(), above, zone);
        store(out, "Bluetooth pairings", v.network().bluetooth(), above, zone);
        store(out, "Device", List.of(v.device()), above, zone);
        store(out, "Apps", v.apps().apps(), above, zone);
        store(out, "App usage", v.usage().sessions(), above, zone);
        store(out, "Notifications", v.traces().notifications(), above, zone);
        // the stores that hold plain values, one line each
        store(out, "Blocked numbers", v.people().blocked().stream().map(n -> "- " + text(n)).toList(), above, zone);
        store(out, "Open tabs", v.browser().openTabs().stream().map(u -> "- " + text(u)).toList(), above, zone);
        store(out, "Last used", v.usage().lastUsed().entrySet().stream().map(e -> "- " + e.getKey() + " " + e.getValue()).sorted()
                .toList(), above, zone);
        return out.toString();
    }

    /**
     * {@code --seeds <n> --pool <file> --out <dir> [--above <n>] [--bundles <file>] [--language <tag>] [--country <cc>]}, as
     * {@link PlanHarness}: writes {@code phone-<seed>.txt} for each seed whose plan is built, over the persona classes.
     * The file names the seed and nothing of the class, which is the story. {@code --above 0} writes every item. Without
     * {@code --bundles} the texts are those of the test bundle, which a reader takes for tells.
     */
    public static void main(String[] args) throws IOException {
        Map<String, String> a = PlanHarness.arguments(args);
        PoolRead read = PlanHarness.readPool(a);
        Config c = PlanHarness.config(a, read);
        Path dir = Path.of(a.get("out"));
        Files.createDirectories(dir);
        int above = Integer.parseInt(a.getOrDefault("above", String.valueOf(ABOVE)));
        int year = c.now().atZone(ZoneOffset.UTC).getYear();
        int written = 0;
        for (int n = 0; n < c.seeds(); n++) {
            PersonaProfile answers = PlanHarness.profile(c, n, year);
            ContentPlan plan;
            try {
                plan = PlanHarness.build(answers, PlanHarness.seed(n), c.pool(), c.bundles(), c.now());
            } catch (IllegalArgumentException refused) {
                continue; // a class the plan refuses has no phone
            }
            Files.writeString(dir.resolve(String.format(Locale.ROOT, "phone-%04d.txt", n)), render(PhoneViews.of(plan), answers, above), StandardCharsets.UTF_8);
            written++;
        }
        System.out.println("pool: " + read.conversations().size() + " conversations, " + read.errors().size() + " errors; phones: " + written
                + " of " + c.seeds() + " seeds; written to " + dir);
    }

    /** A thread, then its messages indented under it. */
    private static List<String> messages(List<SmsThread> threads) {
        List<String> lines = new ArrayList<>();
        for (SmsThread t : threads) {
            lines.add(line(t, Set.of("messages")));
            t.messages().forEach(m -> lines.add("  " + line(m, Set.of())));
        }
        return lines;
    }

    private static void store(StringBuilder out, String name, List<?> items, int above, ZoneId zone) {
        out.append("\n## ").append(name).append('\n');
        if (items.isEmpty()) {
            out.append("(empty)\n");
        }
        // the lines of threads are made already; the rest is a list of records
        for (String line : items.stream().allMatch(String.class::isInstance) ? items.stream().map(String.class::cast).toList()
                : storeLines(items, above, zone)) {
            out.append(line).append('\n');
        }
    }

    static List<String> storeLines(List<?> items) {
        return storeLines(items, 0, ZoneOffset.UTC);
    }

    /**
     * One line per item. A value that is the same on every item of a store of {@value #SAME_FROM} or more is written once, on a
     * line of its own before the items, so a gallery of thousands does not repeat its size and its camera on each line. A store of
     * more than {@code above} items (0: none) writes out its first and last {@link #EDGE}, and then the counts of all by month and by
     * hour of the day in {@code zone}, from the first instant of the records.
     */
    static List<String> storeLines(List<?> items, int above, ZoneId zone) {
        Set<String> same = new LinkedHashSet<>();
        if (items.size() >= SAME_FROM) {
            same.addAll(fields(items.get(0), Set.of()));
            for (Object item : items) {
                same.retainAll(fields(item, Set.of()));
            }
        }
        List<String> lines = new ArrayList<>();
        if (!same.isEmpty()) {
            lines.add("(the same on every item: " + String.join(" ", same) + ")");
        }
        boolean summary = above > 0 && items.size() > above;
        if (summary) {
            lines.add("(" + items.size() + " items: the first and the last " + EDGE + " are written out, then the counts of all of them)");
        }
        for (int i = 0; i < items.size(); i++) {
            if (summary && i >= EDGE && i < items.size() - EDGE) {
                if (i == EDGE) {
                    lines.add("(" + (items.size() - 2 * EDGE) + " items not written out)");
                }
                continue;
            }
            List<String> own = new ArrayList<>(fields(items.get(i), Set.of()));
            own.removeAll(same);
            lines.add("- " + items.get(i).getClass().getSimpleName() + " " + String.join(" ", own));
        }
        if (summary) {
            lines.addAll(counts(items, zone));
        }
        return lines;
    }

    /** The counts by month and by hour of the day of the first instant of the records; none for records without one. */
    private static List<String> counts(List<?> items, ZoneId zone) {
        Class<?> type = items.get(0).getClass();
        if (!type.isRecord()) {
            return List.of();
        }
        RecordComponent at = Arrays.stream(type.getRecordComponents()).filter(c -> c.getType() == Instant.class).findFirst().orElse(null);
        if (at == null) {
            return List.of();
        }
        Map<String, Integer> months = new TreeMap<>();
        int[] hours = new int[24];
        for (Object item : items) {
            if (get(item, at) instanceof Instant when) {
                ZonedDateTime local = when.atZone(zone);
                months.merge(YearMonth.from(local).toString(), 1, Integer::sum);
                hours[local.getHour()]++;
            }
        }
        List<String> perHour = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            perHour.add(String.format(Locale.ROOT, "%02d=%d", h, hours[h]));
        }
        return List.of("Per month (" + at.getName() + "): " + months.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining(" ")), "Per hour of the day in " + zone + " (" + at.getName() + "): " + String.join(" ", perHour));
    }


    private static String line(Object item, Set<String> skip) {
        return "- " + item.getClass().getSimpleName() + " " + String.join(" ", fields(item, skip));
    }

    /** {@code name=value} for each component of a record that has a value, not an origin and is not in {@code skip}. */
    private static List<String> fields(Object record, Set<String> skip) {
        List<String> out = new ArrayList<>();
        if (!record.getClass().isRecord()) {
            out.add(text(record));
            return out;
        }
        for (RecordComponent c : record.getClass().getRecordComponents()) {
            // the facts a record presumes are a note of the checker, written to no store of the phone
            if (c.getType() == Origin.class || skip.contains(c.getName()) || c.getName().equals("presumes")) {
                continue;
            }
            Object value = get(record, c);
            if (!blank(value)) {
                out.add(c.getName() + "=" + text(value));
            }
        }
        return out;
    }

    private static Object get(Object record, RecordComponent c) {
        try {
            c.getAccessor().setAccessible(true);
            return c.getAccessor().invoke(record);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException(record.getClass() + "." + c.getName(), e);
        }
    }

    private static boolean blank(Object value) {
        return value == null || value instanceof Collection<?> c && c.isEmpty() || value instanceof Map<?, ?> m && m.isEmpty();
    }

    private static String text(Object value) {
        if (value instanceof String s) {
            return "\"" + s.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n") + "\"";
        }
        if (value instanceof Collection<?> c) {
            // an immutable set is walked in an order that differs from one run of the machine to the next
            Stream<String> parts = c.stream().map(PhoneRenderer::text);
            return (value instanceof Set<?> ? parts.sorted() : parts).collect(Collectors.joining(", ", "[", "]"));
        }
        if (value instanceof Map<?, ?> m) {
            return m.entrySet().stream().map(e -> text(e.getKey()) + "=" + text(e.getValue())).sorted()
                    .collect(Collectors.joining(", ", "{", "}"));
        }
        if (value.getClass().isRecord()) {
            return value.getClass().getSimpleName() + "{" + String.join(", ", fields(value, Set.of())) + "}";
        }
        return value.toString().replace("\r", "\\r").replace("\n", "\\n");
    }
}
