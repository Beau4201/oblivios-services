// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
import org.junit.jupiter.api.Test;

class SavedImagesTest {
    private static final String HEAD = "# source: s\n# licence: l\n# version: v\n# id\tsubset\tlicense\tauthor\tprofile\tlanding\tclasses\n";

    private static String row(String id, String classes) {
        return id + "\ttrain\thttps://creativecommons.org/licenses/by/2.0/\tAn Author\thttps://p.example/" + id
                + "\thttps://l.example/" + id + "\t" + classes + "\n";
    }

    private static final String PICTURES = HEAD
            + row("00000000000000a1", "Dog;Animal")
            + row("00000000000000a2", "Cat;Animal")
            + row("00000000000000a3", "Tree;Plant");

    private static final String SUBJECTS = "# source: s\n# licence: l\n# version: v\n"
            + "dog\tDog\n" + "pets\tDog;Cat\n" + "anything\t*\n";

    private static SavedImages images() {
        return SavedImages.of(new StringReader(PICTURES), new StringReader(SUBJECTS));
    }

    @Test
    void readsThePicturesWithTheirCreditAndClasses() {
        SavedImages.Picture p = images().picture("00000000000000a2").orElseThrow();
        assertEquals("An Author", p.author());
        assertEquals("https://p.example/00000000000000a2", p.profile());
        assertEquals("https://l.example/00000000000000a2", p.landing());
        assertEquals(Set.of("Cat", "Animal"), p.classes());
        assertEquals(3, images().pictures().size());
        assertTrue(images().picture("00000000000000ff").isEmpty());
    }

    @Test
    void aSubjectGetsOnlyAPictureOfItsClasses() {
        for (long seed = 0; seed < 20; seed++) {
            assertEquals("00000000000000a1", images().pick("dog", Set.of(), rng(seed)).orElseThrow().id());
        }
    }

    @Test
    void aPictureIsNotGivenTwice() {
        Set<String> used = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            Optional<SavedImages.Picture> p = images().pick("anything", used, rng(i));
            assertTrue(p.isPresent());
            assertTrue(used.add(p.get().id()), "given twice: " + p.get().id());
        }
        assertTrue(images().pick("anything", used, rng(9)).isEmpty(), "the pool is used up");
    }

    @Test
    void whenTheSubjectsPicturesAreUsedAnyOtherUnusedPictureServes() {
        Set<String> used = Set.of("00000000000000a1");
        SavedImages.Picture p = images().pick("dog", used, rng(1)).orElseThrow();
        assertFalse(used.contains(p.id()));
    }

    @Test
    void aSubjectWithTwoClassesDrawsFromBothAndAnUnknownSubjectFromAll() {
        Set<String> seen = new HashSet<>();
        Set<String> seenAll = new HashSet<>();
        for (long seed = 0; seed < 60; seed++) {
            seen.add(images().pick("pets", Set.of(), rng(seed)).orElseThrow().id());
            seenAll.add(images().pick("not-a-subject", Set.of(), rng(seed)).orElseThrow().id());
        }
        assertEquals(Set.of("00000000000000a1", "00000000000000a2"), seen);
        assertEquals(3, seenAll.size());
        assertTrue(images().knows("dog"));
        assertFalse(images().knows("not-a-subject"));
    }

    @Test
    void refusesWhatItCannotTrust() {
        assertThrows(IllegalStateException.class, () -> read(HEAD + row("not-sixteen-hex!!", "Dog"), SUBJECTS));
        assertThrows(IllegalStateException.class,
                () -> read(HEAD + row("00000000000000a1", "Dog") + row("00000000000000a1", "Cat"), SUBJECTS));
        assertThrows(IllegalStateException.class, () -> read(HEAD + row("00000000000000a1", ""), SUBJECTS));
        assertThrows(IllegalStateException.class,
                () -> read(HEAD + "00000000000000a1\ttrain\thttps://x\t\"Quoted\"\tp\tl\tDog\n", SUBJECTS));
        assertThrows(IllegalStateException.class,
                () -> read(HEAD + "00000000000000a1\ttrain\thttp://insecure\tA\tp\tl\tDog\n", SUBJECTS));
        // a class that no picture has is a typo in the map
        assertThrows(IllegalStateException.class, () -> read(PICTURES, SUBJECTS + "cow\tCow\n"));
        assertThrows(IllegalStateException.class, () -> read(PICTURES, SUBJECTS + "dog\tCat\n"));
    }

    @Test
    void theShippedListHoldsEveryPictureOfTheGateAndEverySubjectHasAPicture() {
        SavedImages shipped = SavedImages.shipped();
        assertEquals(1793, shipped.pictures().size(), "the pictures that pass the gate (decoy-content-sources.md)");
        for (String subject : shipped.subjects()) {
            assertTrue(shipped.pick(subject, Set.of(), rng(1)).isPresent(), subject);
            assertTrue(shipped.matching(subject) > 0, "no picture fits " + subject);
        }
    }

    /** Not java.util.Random: its first draws of near seeds are nearly equal. */
    private static RandomGenerator rng(long seed) {
        return RandomGeneratorFactory.of("L64X128MixRandom").create(seed);
    }

    private static SavedImages read(String pictures, String subjects) {
        return SavedImages.of(new StringReader(pictures), new StringReader(subjects));
    }
}
