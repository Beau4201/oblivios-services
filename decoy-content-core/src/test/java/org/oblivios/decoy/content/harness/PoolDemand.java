// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.harness;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.chronicle.DayKind;
import org.oblivios.decoy.content.harness.PlanHarness.Config;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.pool.ConversationPlacer;
import org.oblivios.decoy.content.pool.Demand;
import org.oblivios.decoy.content.pool.PoolRead;
import org.oblivios.decoy.content.pool.Supply;

/**
 * Builds plans over the persona classes and writes the places of the threads that the pool left empty, one row per kind
 * of place, so that the writer is briefed for exactly those (plan Task 27, {@code briefs.py --demand}). A row says who
 * the persona is (its life stages, facts and the kinds of day its chronicle has) and what the conversation must match
 * (the relation, the age band of both sides in ten years, their genders and registers); {@code count} is the places
 * of that kind over all plans. The comment lines at the top hold what the run measured: the conversations per plan,
 * the close contacts without a thread, what the pool lost to each check and where the supply of the missing places
 * ended. The rewriter changes nothing and the judge accepts all, as in {@link PlanHarness}.
 *
 * <p>Groups have no row: their gap is a line of {@code Placed.unfilled}, and a group has no one contact to brief for.
 */
public final class PoolDemand {
    /** The contacts owed this many conversations or more are the close ones, the line the placer draws for its reserve. */
    static final int CLOSE = 2;
    static final String HEADER = "stages\trelation\tage\tgender\tregister\tfacts\tdays\tcount";

    /**
     * {@code rows}: the first seven columns of a row, tab-separated, to the places of that kind. {@code limits}: the
     * missing places by the stage where the supply ended ({@link #limit}). {@code ineligible}: the conversations
     * lost to each check, summed over the plans.
     */
    public record Result(int plans, int refused, List<Integer> conversations, int closeContacts, int closeWithoutThread,
            long poolSeen, long eligibleSeen, Map<String, Long> ineligible, Map<String, Long> limits, Map<String, Integer> rows) {
        public Result {
            conversations = List.copyOf(conversations);
            ineligible = Collections.unmodifiableMap(new TreeMap<>(ineligible));
            limits = Collections.unmodifiableMap(new TreeMap<>(limits));
            rows = Collections.unmodifiableMap(new TreeMap<>(rows));
        }

        /** The places of every row. */
        public int places() {
            return rows.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    private PoolDemand() {}

    public static Result run(Config c) {
        Map<String, Long> ineligible = new TreeMap<>();
        Map<String, Long> limits = new TreeMap<>();
        Map<String, Integer> rows = new TreeMap<>();
        List<Integer> conversations = new ArrayList<>();
        int plans = 0;
        int refused = 0;
        int close = 0;
        int closeEmpty = 0;
        long pool = 0;
        long eligible = 0;
        int year = c.now().atZone(ZoneOffset.UTC).getYear();
        for (int n = 0; n < c.seeds(); n++) {
            PersonaProfile profile = PlanHarness.profile(c, n, year);
            ContentPlan p;
            try {
                p = PlanHarness.build(profile, PlanHarness.seed(n), c.pool(), c.bundles(), c.now());
            } catch (IllegalArgumentException e) {
                PlanHarness.refusal(e);
                refused++;
                continue;
            }
            plans++;
            conversations.add(p.conversations().size());
            Supply s = p.supply();
            pool += s.pool();
            eligible += s.eligible();
            s.ineligible().forEach((why, count) -> ineligible.merge(why, (long) count, Long::sum));
            close += (int) p.world().people().stream().filter(x -> x.phone() != null && ConversationPlacer.weight(x.relation()) >= CLOSE).count();
            for (Demand d : s.demand()) {
                closeEmpty += ConversationPlacer.weight(d.relation()) >= CLOSE && d.missing() == d.wanted() ? 1 : 0;
                limits.merge(limit(d), (long) d.missing(), Long::sum);
                rows.merge(key(p.persona(), d), d.missing(), Integer::sum);
            }
        }
        return new Result(plans, refused, conversations, close, closeEmpty, pool, eligible, ineligible, limits, rows);
    }

    /**
     * Where the supply of a contact's places ended, the first that holds: {@code relation} (no eligible conversation
     * of the relation), {@code sides} (none fits the ages, genders and registers of both), then of the candidates that
     * fit the larger loss, {@code place} (the world or the chronicle had no place for it) or {@code judge} (the rewrite or
     * the judge refused it), and {@code used} when neither lost any: the rest went to other contacts or the tries ran out.
     */
    static String limit(Demand d) {
        if (d.ofRelation() == 0) {
            return "relation";
        }
        if (d.fitting() == 0) {
            return "sides";
        }
        if (d.unplaceable() == 0 && d.refused() == 0) {
            return "used";
        }
        return d.unplaceable() >= d.refused() ? "place" : "judge";
    }

    private static String key(Persona persona, Demand d) {
        Set<DayKind> days = d.dayKinds().stream().filter(k -> k != DayKind.ANY).collect(Collectors.toSet());
        return String.join("\t", names(persona.stages()), d.relation().name(), band(d.ownAge(), 16) + "/" + band(d.contactAge(), 12),
                d.ownGender() + "/" + d.contactGender(), d.ownRegister() + "/" + d.contactRegister(), names(persona.facts()), names(days));
    }

    private static <E extends Enum<E>> String names(Set<E> set) {
        return set.isEmpty() ? "-" : set.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
    }

    /** The ten years the age is in ({@code 30-39}), from {@code floor} up where the decade starts below it. */
    static String band(int age, int floor) {
        return Math.max(floor, age / 10 * 10) + "-" + Math.min(100, age / 10 * 10 + 9);
    }

    /** The comment lines of what the run measured, then the header and one row per kind of place, the most missing first. */
    static void write(Result r, Path out) {
        List<Integer> sorted = new ArrayList<>(r.conversations());
        Collections.sort(sorted);
        int plans = Math.max(1, r.plans());
        List<String> lines = new ArrayList<>();
        lines.add("# plans: " + r.plans() + ", refused: " + r.refused());
        lines.add("# conversations per plan: median " + (sorted.isEmpty() ? 0 : sorted.get(sorted.size() / 2)) + ", least "
                + (sorted.isEmpty() ? 0 : sorted.get(0)) + ", most " + (sorted.isEmpty() ? 0 : sorted.get(sorted.size() - 1)));
        lines.add(String.format(Locale.ROOT, "# close contacts (owed %d or more): %d, without a conversation: %d (%.1f percent)", CLOSE,
                r.closeContacts(), r.closeWithoutThread(), r.closeContacts() == 0 ? 0.0 : 100.0 * r.closeWithoutThread() / r.closeContacts()));
        lines.add(String.format(Locale.ROOT, "# per plan the pool holds %.1f conversations and %.1f are eligible; lost to a check, first failed: %s",
                (double) r.poolSeen() / plans, (double) r.eligibleSeen() / plans,
                r.ineligible().entrySet().stream().map(e -> e.getKey() + " " + String.format(Locale.ROOT, "%.1f", (double) e.getValue() / plans))
                        .collect(Collectors.joining(", "))));
        lines.add("# missing places " + r.places() + ", by where the supply ended: " + r.limits().entrySet().stream()
                .map(e -> e.getKey() + " " + e.getValue()).collect(Collectors.joining(", ")));
        lines.add(HEADER);
        r.rows().entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> lines.add(e.getKey() + "\t" + e.getValue()));
        try (Writer w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            w.write(String.join("\n", lines) + "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** {@code --seeds <n> --pool <file> --out <tsv> [--bundles <file>] [--language <tag>] [--country <cc>]}, as {@link PlanHarness}. */
    public static void main(String[] args) throws IOException {
        Map<String, String> a = PlanHarness.arguments(args);
        PoolRead read = PlanHarness.readPool(a);
        Result r = run(PlanHarness.config(a, read));
        Path out = Path.of(a.get("out"));
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        write(r, out);
        System.out.println("pool: " + read.conversations().size() + " conversations, " + read.errors().size() + " errors; plans: " + r.plans()
                + ", refused: " + r.refused() + "; missing places: " + r.places() + " in " + r.rows().size() + " rows; written to " + out);
    }
}
