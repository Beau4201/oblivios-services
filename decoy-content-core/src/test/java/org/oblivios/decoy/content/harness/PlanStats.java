package org.oblivios.decoy.content.harness;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.oblivios.decoy.content.harness.PlanHarness.Config;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.pool.PoolRead;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;

/**
 * What a plan holds, counted per surface over many plans, for the comparison with what a used phone holds (plan Task
 * 14b, step 3): one row per measure with the least, the 10th percentile, the median, the 90th percentile and the most
 * over the plans that were built. The plans are those of {@link PlanHarness} (same classes, seeds, rewriter and judge).
 */
public final class PlanStats {
    private PlanStats() {}

    /** The measures of one plan, in the order of the report. */
    static Map<String, Double> measure(ContentPlan p, Config c) {
        Map<String, Double> m = new LinkedHashMap<>();
        double days = Math.max(1.0, Duration.between(p.chronicle().phoneStart(), c.now()).toDays());
        m.put("phone age, days", days);
        m.put("contacts", (double) p.people().contacts().size());
        m.put("calls", (double) p.people().calls().size());
        m.put("calls a day", p.people().calls().size() / days);
        m.put("voicemails", (double) p.people().voicemails().size());
        m.put("threads", (double) p.people().threads().size());
        double messages = p.people().threads().stream().mapToInt(t -> t.messages().size()).sum();
        m.put("messages", messages);
        m.put("messages a day", messages / days);
        m.put("calendar events", (double) p.calendar().events().size());
        m.put("alarms", (double) p.calendar().alarms().size());
        m.put("notes", (double) p.calendar().notes().size());
        m.put("saved wifi", (double) p.network().wifi().size());
        m.put("bluetooth pairs", (double) p.network().bluetooth().size());
        m.put("apps", (double) p.apps().apps().size());
        m.put("browser history", (double) p.browser().history().size());
        m.put("bookmarks", (double) p.browser().bookmarks().size());
        m.put("vault logins", (double) p.vault().entries().size());
        m.put("mail messages", (double) p.mail().messages().size());
        m.put("notifications", (double) p.traces().notifications().size());
        m.put("usage sessions", (double) p.usage().sessions().size());
        EnumMap<MediaKind, Integer> kinds = new EnumMap<>(MediaKind.class);
        for (MediaItem i : p.media().items()) {
            kinds.merge(i.kind(), 1, Integer::sum);
        }
        for (MediaKind k : MediaKind.values()) {
            m.put("media " + k.name().toLowerCase(Locale.ROOT), (double) kinds.getOrDefault(k, 0));
        }
        m.put("media total", (double) p.media().items().size());
        return m;
    }

    /** One row per measure: {@code name, least, p10, median, p90, most}. */
    static List<String> report(Map<String, List<Double>> values, int plans, int refused) {
        List<String> lines = new ArrayList<>();
        lines.add("# plans: " + plans + ", refused: " + refused);
        lines.add("measure\tleast\tp10\tmedian\tp90\tmost");
        values.forEach((name, list) -> {
            List<Double> s = list.stream().sorted().toList();
            if (s.isEmpty()) {
                return;
            }
            lines.add(String.format(Locale.ROOT, "%s\t%.2f\t%.2f\t%.2f\t%.2f\t%.2f", name, s.get(0), at(s, 0.10), at(s, 0.50), at(s, 0.90),
                    s.get(s.size() - 1)));
        });
        return lines;
    }

    private static double at(List<Double> sorted, double q) {
        return sorted.get((int) Math.min(sorted.size() - 1, Math.floor(q * sorted.size())));
    }

    public static void run(Config c, Path out) throws IOException {
        Map<String, List<Double>> values = new LinkedHashMap<>();
        Map<String, Integer> vaultDomains = new java.util.TreeMap<>();
        int plans = 0;
        int refused = 0;
        for (int n = 0; n < c.seeds(); n++) {
            PersonaProfile profile = PlanHarness.profile(c, n);
            ContentPlan p;
            try {
                p = PlanHarness.build(profile, PlanHarness.seed(n), c.pool(), c.bundles(), c.now());
            } catch (IllegalArgumentException e) {
                PlanHarness.refusal(e);
                refused++;
                continue;
            }
            plans++;
            measure(p, c).forEach((k, v) -> values.computeIfAbsent(k, x -> new ArrayList<>()).add(v));
            p.vault().entries().forEach(e -> vaultDomains.merge(e.domain(), 1, Integer::sum));
        }
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        List<String> lines = new ArrayList<>(report(values, plans, refused));
        // the domains of the vaults: a domain in every plan is a signature of the population
        final int built = plans;
        vaultDomains.forEach((d, n) -> lines.add("# vault domain " + d + " in " + n + " of " + built + " plans"));
        Files.write(out, lines, StandardCharsets.UTF_8);
        System.out.println("plans: " + plans + ", refused: " + refused + "; written to " + out);
    }

    /** {@code --seeds <n> --pool <file> --out <tsv> [--bundles <file>] [--language <tag>] [--country <cc>]}, as {@link PlanHarness}. */
    public static void main(String[] args) throws IOException {
        Map<String, String> a = PlanHarness.arguments(args);
        PoolRead read = PlanHarness.readPool(a);
        run(PlanHarness.config(a, read), Path.of(a.get("out")));
    }
}
