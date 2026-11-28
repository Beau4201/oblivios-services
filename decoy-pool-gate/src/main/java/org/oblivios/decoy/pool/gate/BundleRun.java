// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.pool.gate;

import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundleGate;
import org.oblivios.decoy.content.bundle.BundleLine;
import org.oblivios.decoy.content.bundle.BundleRead;
import org.oblivios.decoy.content.bundle.BundleReader;
import org.oblivios.decoy.content.lang.LanguagePack;

/**
 * {@code PoolGate --bundles <file or folder> <out-file>}: reads every {@code *.bundle} file, drops each bundle that
 * fails a gate whole, and writes the rest to one bundle file.
 */
final class BundleRun {
    private BundleRun() {}

    static int gate(Path in, Path out, Map<String, EntityScan.Names> scan, Set<String> deny, Set<String> rejected,
            PrintStream print) throws IOException {
        Map<String, Integer> dropped = new LinkedHashMap<>();
        Stream.of("schema", "bundle", "denied", "rejected").forEach(g -> dropped.put(g, 0));
        List<Path> files;
        try (Stream<Path> list = Files.isDirectory(in) ? Files.list(in) : Stream.of(in)) {
            files = list.filter(f -> f.getFileName().toString().endsWith(".bundle")).sorted().toList();
        }
        List<Bundle> kept = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        int longest = Words.longest(deny);
        for (Path file : files) {
            BundleRead read = BundleReader.read(new StringReader(Files.readString(file, StandardCharsets.UTF_8)));
            for (String error : read.errors()) {
                drop("schema", file.getFileName() + " " + error, dropped, print);
            }
            for (Bundle b : read.bundles()) {
                if (!ids.add(b.id())) {
                    drop("schema", file.getFileName() + " " + b.id() + ": an id used twice", dropped, print);
                    continue;
                }
                if (!scan.containsKey(b.lang()) || !LanguagePack.available().contains(b.lang())) {
                    print.println("no name list or no language data for " + b.lang() + ": give --names scan-names-" + b.lang() + ".txt");
                    return 2;
                }
                EntityScan.Names names = scan.get(b.lang());
                List<String> found = BundleGate.findings(b, LanguagePack.of(b.lang()), t -> EntityScan.findings(t, names));
                String denied = b.lines().stream()
                        .flatMap(l -> Words.found(Words.of(l.text().toLowerCase(Locale.ROOT)), deny, longest).stream())
                        .findFirst().orElse(null);
                if (!found.isEmpty()) {
                    drop("bundle", b.id() + ": " + found.get(0), dropped, print);
                    found.stream().skip(1).forEach(f -> print.println("also " + b.id() + ": " + f)); // a repair needs all
                } else if (denied != null) {
                    drop("denied", b.id() + ": " + denied, dropped, print);
                } else if (rejected.contains(b.id())) {
                    drop("rejected", b.id() + ": rejected by the judge", dropped, print);
                } else {
                    kept.add(b);
                }
            }
        }
        Files.writeString(out, write(kept), StandardCharsets.UTF_8);
        dropped.forEach((gate, n) -> print.println(gate + " " + n));
        print.println("kept " + kept.size());
        return kept.isEmpty() ? 1 : 0;
    }

    private static void drop(String gate, String what, Map<String, Integer> dropped, PrintStream print) {
        dropped.merge(gate, 1, Integer::sum);
        print.println("dropped " + gate + " " + what);
    }

    private static String write(List<Bundle> bundles) {
        StringBuilder out = new StringBuilder("#format 1\n");
        for (Bundle b : bundles) {
            out.append("#bundle id=").append(b.id()).append(" lang=").append(b.lang()).append(" gender=")
                    .append(b.gender()).append(" age=").append(b.ageMin())
                    .append('-').append(b.ageMax()).append(" requires=").append(facts(b.requires(), "-")).append('\n');
            for (BundleLine l : b.lines()) {
                out.append(l.kind()).append(' ');
                if (!l.presumes().isEmpty()) {
                    out.append("[presumes=").append(facts(l.presumes(), "")).append("] ");
                }
                out.append(l.text().replace("\n", "\\n")).append('\n');
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static String facts(Set<? extends Enum<?>> facts, String none) {
        return facts.isEmpty() ? none
                : facts.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
    }
}
