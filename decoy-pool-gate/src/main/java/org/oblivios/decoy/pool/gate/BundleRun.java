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
 * {@code PoolGate --bundles <file or folder> <out-file>}: reads every {@code *.bundle} file, removes each line that
 * fails a gate, and writes the bundles to one bundle file. A bundle falls whole when the reader refuses it, when no line
 * of it is left, or when {@code --reject} names it. In the counts, {@code bundle} and {@code denied} are lines.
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
                LanguagePack pack = LanguagePack.of(b.lang());
                List<BundleLine> good = new ArrayList<>();
                for (int i = 0; i < b.lines().size(); i++) {
                    BundleLine line = b.lines().get(i);
                    // every finding is about one line, so each line is held to the gate alone and only it goes (ADR-363)
                    List<String> found = BundleGate.findings(with(b, List.of(line)), pack,
                            t -> EntityScan.findings(t, names));
                    String denied = Words.found(Words.of(line.text().toLowerCase(Locale.ROOT)), deny, longest).stream()
                            .findFirst().orElse(null);
                    String at = b.id() + " line " + (i + 1) + " (" + line.kind() + "): ";
                    if (!found.isEmpty()) {
                        count("bundle", "removed", at + found.get(0).substring(found.get(0).indexOf("): ") + 3),
                                dropped, print);
                    } else if (denied != null) {
                        count("denied", "removed", at + denied, dropped, print);
                    } else {
                        good.add(line);
                    }
                }
                if (rejected.contains(b.id())) {
                    drop("rejected", b.id() + ": rejected in the reading", dropped, print);
                } else if (good.isEmpty()) {
                    print.println("dropped empty " + b.id() + ": no line left");
                } else {
                    kept.add(with(b, good));
                }
            }
        }
        Files.writeString(out, write(kept), StandardCharsets.UTF_8);
        dropped.forEach((gate, n) -> print.println(gate + " " + n));
        print.println("kept " + kept.size());
        return kept.isEmpty() ? 1 : 0;
    }

    private static Bundle with(Bundle b, List<BundleLine> lines) {
        return new Bundle(b.id(), b.lang(), b.gender(), b.ageMin(), b.ageMax(), b.requires(), lines);
    }

    private static void drop(String gate, String what, Map<String, Integer> dropped, PrintStream print) {
        count(gate, "dropped", what, dropped, print);
    }

    private static void count(String gate, String done, String what, Map<String, Integer> dropped, PrintStream print) {
        dropped.merge(gate, 1, Integer::sum);
        print.println(done + " " + gate + " " + what);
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
