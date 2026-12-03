// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;

class BundleReaderTest {
    /** The table the brief script reads; it lies in the sibling checkout, as the pool tools do. */
    private static final Path TABLE = Path.of("../../oblivios-foundation/tools/decoy-pool/bundle-kinds.tsv");
    private static final String HEAD = "#format 1\n#bundle id=a-1 lang=nl gender=FEMALE age=20-40 requires=CAR,WORKS\n";

    private static BundleRead read(String text) {
        return BundleReader.read(new StringReader(text));
    }

    @Test
    void readsABundle() {
        BundleRead r = read(HEAD + "NOTE_SHOPPING zz\\nyy\nCALENDAR_GYM [presumes=PARTNER] xx {TIME}\n");
        assertEquals(List.of(), r.errors());
        assertEquals(List.of(new Bundle("a-1", "nl", Gender.FEMALE, 20, 40, Set.of(Fact.CAR, Fact.WORKS), List.of(
                new BundleLine(BundleKind.NOTE_SHOPPING, "zz\nyy", Set.of()),
                new BundleLine(BundleKind.CALENDAR_GYM, "xx {TIME}", Set.of(Fact.PARTNER))))), r.bundles());
    }

    @Test
    void oversizedLineIsRefused() {
        String longest = "x".repeat(BundleReader.MAX_CHARS);
        assertEquals(1, read(HEAD + "NOTE_TODO " + longest + "\n").bundles().size());
        BundleRead r = read(HEAD + "NOTE_TODO " + longest + "x\n");
        assertEquals(List.of(), r.bundles());
        assertTrue(r.errors().get(0).startsWith("line 3: "), r.errors().toString());
        String full = "NOTE_TODO x\n".repeat(BundleReader.MAX_LINES);
        assertEquals(1, read(HEAD + full).bundles().size());
        assertEquals(List.of(), read(HEAD + full + "NOTE_TODO x\n").bundles());
    }

    @Test
    void aBlankTextAndACharacterThatHidesAreRefused() {
        for (String line : List.of("NOTE_TODO    ", "NOTE_TODO \\n\\n", "NOTE_TODO zz\u0000yy", "NOTE_TODO zz‮yy",
                "NOTE_TODO zz\tyy")) {
            BundleRead r = read(HEAD + line + "\n");
            assertEquals(List.of(), r.bundles(), line);
            assertEquals(1, r.errors().size(), line + r.errors());
        }
    }

    @Test
    void badBundleIsSkippedAndTheRestRead() {
        String good = "#bundle id=good lang=nl gender=MALE age=20-40 requires=-\nNOTE_TODO x\n";
        for (String bad : List.of("#bundle id=A! lang=nl gender=MALE age=20-40 requires=-\nNOTE_TODO x\n",
                "#bundle id=b lang=nl gender=MALE age=40-20 requires=-\nNOTE_TODO x\n",
                "#bundle id=b lang=nl gender=MALE age=20-40 requires=NOPE\nNOTE_TODO x\n",
                "#bundle id=b lang=nl gender=MALE age=20-40\nNOTE_TODO x\n",
                "#bundle id=b lang=nl age=20-40 requires=-\nNOTE_TODO x\n",
                "#bundle id=b lang=nl gender=OTHER age=20-40 requires=-\nNOTE_TODO x\n",
                "#bundle id=b lang=nl gender=MALE age=20-40 requires=-\nNOTE_NOPE x\n",
                "#bundle id=b lang=nl gender=MALE age=20-40 requires=-\nNOTE_TODO\n",
                "#bundle id=b lang=nl gender=MALE age=20-40 requires=-\n",
                good)) {
            BundleRead r = read("#format 1\n" + good + "\n" + bad);
            assertEquals(List.of("good"), r.bundles().stream().map(Bundle::id).toList(), bad);
            assertEquals(1, r.errors().size(), bad + r.errors());
        }
    }

    @Test
    void aFileWithoutItsFormatLineGivesNothing() {
        BundleRead r = read("#bundle id=a lang=nl gender=MALE age=20-40 requires=-\nNOTE_TODO x\n");
        assertEquals(List.of(), r.bundles());
        assertEquals(1, r.errors().size());
    }

    @Test
    void everyFriendGroupHasItsContextKind() {
        for (var group : org.oblivios.decoy.content.persona.PersonaProfile.FriendGroup.values()) {
            assertEquals(BundleKind.Store.CONTACT, BundleKind.contextOf(group).store(), group.name());
        }
    }

    @Test
    void kindsEqualTheBriefTable() throws IOException {
        List<String> table = new ArrayList<>();
        for (String line : Files.readAllLines(TABLE, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] cells = line.split("\t", -1);
            assertEquals(5, cells.length, line);
            assertTrue(!cells[4].isBlank(), "no instruction: " + line);
            table.add(String.join("\t", List.of(cells).subList(0, 4)));
        }
        List<String> code = new ArrayList<>();
        for (BundleKind k : BundleKind.values()) {
            code.add(k.name() + "\t" + k.store() + "\t" + names(k.slots()) + "\t" + names(k.requires()));
        }
        assertEquals(code, table);
    }

    private static String names(Set<? extends Enum<?>> set) {
        return set.isEmpty() ? "-" : set.stream().sorted((a, b) -> a.ordinal() - b.ordinal()).map(Enum::name).collect(Collectors.joining(","));
    }
}
