// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.harness;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundleRead;
import org.oblivios.decoy.content.bundle.BundleReader;
import org.oblivios.decoy.content.bundle.TestBundles;
import org.oblivios.decoy.content.pool.TestPool;
import org.oblivios.decoy.content.review.ReviewEdits;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.plan.ContentPlanner;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.pool.PoolRead;
import org.oblivios.decoy.content.pool.PoolReader;
import org.oblivios.decoy.content.pool.TestPool.AcceptAllJudge;
import org.oblivios.decoy.content.pool.TestPool.IdentityRewriter;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.surface.ChosenPhoto;
import org.oblivios.decoy.content.surface.DeviceCameraProfile;
import org.oblivios.decoy.content.surface.ServerProbe;

/**
 * Builds many plans and runs both checkers and the population rules over them, by persona class or with the inputs of
 * the audit ({@code decoy-generator-audit.md}). Seed {@code n} is {@code Seed.of(n, 7919 * n)} and takes class
 * {@code n % classes}; a plan refused with {@link IllegalArgumentException} counts as refused for its class. The rewriter
 * changes nothing and the judge accepts all, because the local model does not exist.
 */
public final class PlanHarness {
    public static final Instant NOW = Instant.parse("2026-11-26T12:00:00Z");
    /** The inputs of the audit: the owner, and the city and zone of each country the harness knows. */
    private static final Map<String, String[]> PLACES = Map.of("NL", new String[] {"utrecht", "Europe/Amsterdam"});
    private static final int EXAMPLES = 3;

    public record Config(List<PersonaClass> classes, int seeds, List<PoolConversation> pool, List<Bundle> bundles,
            Instant now, boolean audit) {
        public Config {
            classes = List.copyOf(classes);
            pool = List.copyOf(pool);
            bundles = List.copyOf(bundles);
        }

        /** With the test bundles. */
        public Config(List<PersonaClass> classes, int seeds, List<PoolConversation> pool, Instant now, boolean audit) {
            this(classes, seeds, pool, TestBundles.all(), now, audit);
        }
    }

    /**
     * {@code plansByRule}: per rule the plans that break it (a population rule: its violations). {@code classes}: per
     * class run, the plans built and refused. {@code examples}: up to three details per rule id, and the refusal
     * messages of a class under {@link #classKey}.
     */
    public record Report(Map<String, Integer> plansByRule, Map<PersonaClass, int[]> classes, int plans, int refused,
            Map<String, List<String>> examples) {
        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Report r) || plans != r.plans || refused != r.refused || !plansByRule.equals(r.plansByRule)
                    || !examples.equals(r.examples) || !classes.keySet().equals(r.classes.keySet())) {
                return false;
            }
            return classes.entrySet().stream().allMatch(e -> Arrays.equals(e.getValue(), r.classes.get(e.getKey())));
        }

        @Override
        public int hashCode() {
            return Objects.hash(plansByRule, plans, refused, examples, classes.keySet());
        }
    }

    private PlanHarness() {}

    public static String classKey(PersonaClass c) {
        return "class " + c.name();
    }

    public static PersonaInputs inputs(String language, String country) {
        String[] place = PLACES.get(country);
        if (place == null) {
            throw new IllegalArgumentException("country: the harness has no city for " + country);
        }
        return new PersonaInputs("Sanne", "de Vries", place[0], country, ZoneId.of(place[1]), Locale.forLanguageTag(language + "-" + country));
    }

    /** 30 months ending 2026-10, each 90 camera photos, 10 screenshots and 8 saved images, as the audit. */
    static VolumeCounts counts() {
        List<MonthCount> months = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            months.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(29 - i), 90, 10, 8, 1_000_000L));
        }
        return new VolumeCounts(months);
    }

    /** A 4080 x 3072 camera with GPS, as the audit; its quantisation table is a test value, not a measured one. */
    static DeviceCameraProfile camera() {
        int[] table = new int[64];
        for (int i = 0; i < 64; i++) {
            table[i] = 8 + i;
        }
        return new DeviceCameraProfile(4080, 3072, List.of(table), "PXL_\\d{8}_\\d{9}\\.jpg", "'PXL_'yyyyMMdd_HHmmssSSS'.jpg'", true);
    }

    /** One plan of {@code profile} as the harness builds it, over a test pool of the seed's own. */
    public static ContentPlan plan(PersonaProfile profile, Seed seed) {
        return build(profile, seed, TestPool.random(5000, Seed.of(17, 17)), TestBundles.all(), NOW);
    }

    /** One plan of {@code profile} as the harness builds it, with the owner's review edits applied. */
    public static ContentPlan plan(PersonaProfile profile, Seed seed, ReviewEdits edits) {
        return plan(profile, seed, edits, List.of());
    }

    /** As above, with the photos that the owner chose at setup. */
    public static ContentPlan plan(PersonaProfile profile, Seed seed, ReviewEdits edits, List<ChosenPhoto> chosen) {
        return ContentPlanner.build(profile,
                TestSetup.inputs(counts(), chosen, List.of(), "AndroidWifi", camera(), ServerProbe.HONOURED, NOW), edits,
                seed, TestPool.random(5000, Seed.of(17, 17)), TestBundles.all(), new IdentityRewriter(), new AcceptAllJudge());
    }

    /** As above for the owner's yes or no to the download of the saved images (ADR-430). */
    public static ContentPlan plan(PersonaProfile profile, Seed seed, boolean savedImages) {
        return ContentPlanner.build(profile,
                TestSetup.inputs(counts(), List.of(), List.of(), "AndroidWifi", camera(), ServerProbe.HONOURED, NOW)
                        .withSavedImages(savedImages),
                ReviewEdits.none(), seed, TestPool.random(5000, Seed.of(17, 17)), TestBundles.all(),
                new IdentityRewriter(), new AcceptAllJudge());
    }

    /** One plan of {@code profile} over the given pool and bundles. */
    public static ContentPlan build(PersonaProfile profile, Seed seed, List<PoolConversation> pool, List<Bundle> bundles,
            Instant now) {
        return build(profile, seed, pool, bundles, now, new AcceptAllJudge());
    }

    /** As above, judged by {@code judge}. */
    public static ContentPlan build(PersonaProfile profile, Seed seed, List<PoolConversation> pool, List<Bundle> bundles,
            Instant now, org.oblivios.decoy.content.pool.Judge judge) {
        return ContentPlanner.build(profile,
                TestSetup.inputs(counts(), List.of(), List.of(), "AndroidWifi", camera(), ServerProbe.HONOURED, now), ReviewEdits.none(),
                seed, pool, bundles, new IdentityRewriter(), judge);
    }

    public static Report run(Config c) {
        return run(c, v -> { });
    }

    /** As {@link #run(Config)}, and every violation of a population rule is given to {@code population} (the report keeps three). */
    public static Report run(Config c, java.util.function.Consumer<Violation> population) {
        return run(c, population, line -> { });
    }

    /**
     * As above, and {@code timing} gets a line {@code plan, milliseconds to build and check it, heap in MiB after it} for every
     * plan built. The lines are outside the {@link Report}, which stays equal across runs.
     */
    public static Report run(Config c, java.util.function.Consumer<Violation> population, java.util.function.Consumer<String> timing) {
        Map<String, Integer> byRule = new TreeMap<>();
        Map<PersonaClass, int[]> classes = new LinkedHashMap<>();
        Map<String, List<String>> examples = new TreeMap<>();
        // shortcut: the views of every plan stay in memory for the population rules; count values per plan instead
        // when a run of 10,000 plans passes the heap
        List<PhoneViews> views = new ArrayList<>();
        List<org.oblivios.decoy.content.Persona> personas = new ArrayList<>();
        int plans = 0;
        int refused = 0;
        for (int n = 0; n < c.seeds(); n++) {
            Seed seed = seed(n);
            PersonaClass cls = classOf(c, n);
            PersonaProfile profile = profile(c, n);
            int[] count = cls == null ? null : classes.computeIfAbsent(cls, k -> new int[2]);
            ContentPlan p;
            long started = System.nanoTime();
            try {
                p = build(profile, seed, c.pool(), c.bundles(), c.now());
            } catch (IllegalArgumentException e) {
                String reason = refusal(e);
                refused++;
                if (count != null) {
                    count[1]++;
                    add(examples, classKey(cls), reason);
                }
                continue;
            }
            plans++;
            if (count != null) {
                count[0]++;
            }
            Set<String> seen = new HashSet<>();
            for (Violation v : Checks.all(p)) {
                if (seen.add(v.ruleId())) {
                    byRule.merge(v.ruleId(), 1, Integer::sum);
                }
                add(examples, v.ruleId(), v.detail());
            }
            Runtime heap = Runtime.getRuntime();
            timing.accept(n + "\t" + (System.nanoTime() - started) / 1_000_000 + "\t" + (heap.totalMemory() - heap.freeMemory() >> 20));
            views.add(PhoneViews.of(p));
            personas.add(p.persona());
        }
        for (Violation v : Checks.population(views, personas, Set.of())) {
            population.accept(v);
            byRule.merge(v.ruleId(), 1, Integer::sum);
            add(examples, v.ruleId(), v.detail());
        }
        return new Report(byRule, classes, plans, refused, examples);
    }

    /**
     * The reason of a refused persona class, which names the field it refuses. Any other {@link IllegalArgumentException}
     * is an error of the generator and is thrown on.
     */
    static String refusal(IllegalArgumentException e) {
        if (e.getMessage() == null || !e.getMessage().matches("[a-zA-Z.]+: .+")) {
            throw e;
        }
        return e.getMessage();
    }

    /** The seed of plan {@code n}. */
    static Seed seed(int n) {
        return Seed.of(n, 7919L * n);
    }

    /** The class plan {@code n} takes; null in an audit run. */
    static PersonaClass classOf(Config c, int n) {
        return c.audit() ? null : c.classes().get(n % c.classes().size());
    }

    /** The answers of plan {@code n}: its class's, or the audit's inputs. */
    static PersonaProfile profile(Config c, int n) {
        PersonaClass cls = classOf(c, n);
        return cls == null ? PersonaProfile.open(inputs("nl", "NL"))
                : cls.profile(inputs(cls.language(), cls.country()), seed(n).stream("harness.class"),
                        java.time.YearMonth.from(c.now().atZone(java.time.ZoneOffset.UTC)));
    }

    private static void add(Map<String, List<String>> examples, String key, String text) {
        List<String> list = examples.computeIfAbsent(key, k -> new ArrayList<>());
        if (list.size() < EXAMPLES) {
            list.add(text);
        }
    }

    public static void main(String[] args) throws IOException {
        Map<String, String> a = arguments(args);
        PoolRead read = readPool(a);
        Config c = config(a, read);
        List<Violation> populationViolations = new ArrayList<>();
        List<String> timing = new ArrayList<>();
        Report r = run(c, populationViolations::add, timing::add);
        Path out = Path.of(a.get("out"));
        // before the first write: a missing directory must not cost the whole run
        for (String key : List.of("out", "timing", "details")) {
            Path parent = a.containsKey(key) ? Path.of(a.get(key)).getParent() : null;
            if (parent != null) {
                Files.createDirectories(parent);
            }
        }
        if (a.containsKey("timing")) {
            List<String> lines = new ArrayList<>(List.of("plan\tms\theapMiB"));
            lines.addAll(timing);
            Files.write(Path.of(a.get("timing")), lines);
            long[] ms = timing.stream().mapToLong(l -> Long.parseLong(l.split("\t")[1])).sorted().toArray();
            if (ms.length > 0) {
                System.out.println("build and check, ms: median " + ms[ms.length / 2] + ", 99th percentile " + ms[(int) Math.ceil(ms.length * 0.99) - 1]
                        + ", maximum " + ms[ms.length - 1] + " over " + ms.length + " plans");
            }
        }
        if (a.containsKey("details")) {
            // every violation of a population rule, one per line: the report keeps three examples a rule
            Files.write(Path.of(a.get("details")), populationViolations.stream().map(v -> v.ruleId() + "\t" + clean(v.detail())).toList());
        }
        write(r, out);
        System.out.println("pool: " + read.conversations().size() + " conversations, " + read.errors().size() + " errors; plans: " + r.plans()
                + ", refused: " + r.refused() + "; written to " + out);
    }

    /** The {@code --key value} pairs of a command line ({@code --audit} alone is {@code audit=true}); {@code seeds}, {@code pool} and {@code out} are required. */
    static Map<String, String> arguments(String[] args) {
        Map<String, String> a = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--audit")) {
                a.put("audit", "true");
            } else if (args[i].startsWith("--") && i + 1 < args.length) {
                a.put(args[i].substring(2), args[++i]);
            } else {
                throw new IllegalArgumentException("unknown argument " + args[i]);
            }
        }
        for (String need : List.of("seeds", "pool", "out")) {
            if (!a.containsKey(need)) {
                throw new IllegalArgumentException("--" + need + " is required");
            }
        }
        return a;
    }

    static PoolRead readPool(Map<String, String> a) throws IOException {
        try (Reader in = Files.newBufferedReader(Path.of(a.get("pool")), StandardCharsets.UTF_8)) {
            return PoolReader.read(in);
        }
    }

    /** The run of the arguments: the persona classes of {@code --language} and {@code --country}, the pool read and the bundles of {@code --bundles} or the test bundles. */
    static Config config(Map<String, String> a, PoolRead read) throws IOException {
        String language = a.getOrDefault("language", "nl");
        String country = a.getOrDefault("country", "NL");
        List<Bundle> bundles = TestBundles.all();
        if (a.containsKey("bundles")) {
            try (Reader in = Files.newBufferedReader(Path.of(a.get("bundles")), StandardCharsets.UTF_8)) {
                BundleRead found = BundleReader.read(in);
                found.errors().forEach(System.err::println);
                bundles = found.bundles();
            }
        }
        return new Config(PersonaClass.all(language, country), Integer.parseInt(a.get("seeds")), read.conversations(),
                bundles, NOW, a.containsKey("audit"));
    }

    /** One line per rule (every rule, 0 included), a blank line, then one line per class. */
    static void write(Report r, Path out) {
        try (Writer w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            w.write("rule\tplans\texample\n");
            for (String id : new java.util.TreeSet<>(Checks.ids())) {
                List<String> ex = r.examples().getOrDefault(id, List.of());
                w.write(id + "\t" + r.plansByRule().getOrDefault(id, 0) + "\t" + (ex.isEmpty() ? "" : clean(ex.get(0))) + "\n");
            }
            w.write("\nclass\tplans\trefused\treason\n");
            for (Map.Entry<PersonaClass, int[]> e : r.classes().entrySet()) {
                List<String> why = r.examples().getOrDefault(classKey(e.getKey()), List.of());
                w.write(e.getKey().name() + "\t" + e.getValue()[0] + "\t" + e.getValue()[1] + "\t" + (why.isEmpty() ? "" : clean(why.get(0))) + "\n");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ');
    }
}
