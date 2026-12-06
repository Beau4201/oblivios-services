// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * The pictures that a decoy may save (ADR-380): the list that the content gate of {@code openimages_gate.py} writes
 * (id, credit, the verified classes) and the map from a subject of the generator to the classes that fit it. A
 * picture is given at most once to one plan, so no saved image of a decoy repeats. A file the reader refuses is an
 * error: a decoy is never built from part of a list.
 */
public final class SavedImages {
    /** The id of an Open Images picture, which is also the name of its file. */
    private static final Pattern ID = Pattern.compile("[0-9a-f]{16}");
    private static final String ANY = "*";
    private static volatile SavedImages shipped;

    /** One picture and the credit CC BY asks for; the author and the pages are never shown in the decoy. */
    public record Picture(String id, String subset, String license, String author, String profile, String landing,
            Set<String> classes) {}

    private final List<Picture> pictures;
    private final Map<String, Picture> byId = new HashMap<>();
    /** Subject to classes; an empty set is any picture. */
    private final Map<String, Set<String>> subjects = new LinkedHashMap<>();
    private final String version;

    private SavedImages(Reader pictureList, Reader subjectMap) {
        List<Picture> read = new ArrayList<>();
        String listVersion = Tables.read("saved/images.tsv", pictureList, 7, c -> {
            String id = c[0];
            if (!ID.matcher(id).matches()) {
                throw new IllegalArgumentException("'" + id + "' is no Open Images id");
            }
            for (String cell : c) {
                if (cell.contains("\"")) {
                    throw new IllegalArgumentException("a quoted cell is not read: " + cell);
                }
            }
            if (!c[2].startsWith("https://")) {
                throw new IllegalArgumentException("the licence of " + id + " is no https address");
            }
            if (c[6].isEmpty()) {
                throw new IllegalArgumentException(id + " has no class");
            }
            Picture p = new Picture(id, c[1], c[2], c[3], c[4], c[5], Set.of(c[6].split(";")));
            if (byId.put(id, p) != null) {
                throw new IllegalArgumentException(id + " is listed twice");
            }
            read.add(p);
        });
        read.sort((a, b) -> a.id().compareTo(b.id()));
        this.pictures = Collections.unmodifiableList(read);
        Set<String> held = new HashSet<>();
        pictures.forEach(p -> held.addAll(p.classes()));
        String mapVersion = Tables.read("saved/subjects.tsv", subjectMap, 2, c -> {
            Set<String> classes = c[1].equals(ANY) ? Set.of() : Set.of(c[1].split(";"));
            if (c[1].isEmpty() || !held.containsAll(classes)) {
                throw new IllegalArgumentException("the classes of " + c[0] + " are not all in the list: " + c[1]);
            }
            if (subjects.put(c[0], classes) != null) {
                throw new IllegalArgumentException(c[0] + " is mapped twice");
            }
        });
        this.version = listVersion + "; " + mapVersion;
    }

    /** The list and the map from two readers; a test and the shipped copy both come through here. */
    public static SavedImages of(Reader pictureList, Reader subjectMap) {
        return new SavedImages(pictureList, subjectMap);
    }

    /** The list and the map that are built into the library. */
    public static SavedImages shipped() {
        SavedImages found = shipped;
        if (found == null) {
            found = new SavedImages(Tables.open("saved/images.tsv"), Tables.open("saved/subjects.tsv"));
            shipped = found;
        }
        return found;
    }

    public List<Picture> pictures() {
        return pictures;
    }

    public Optional<Picture> picture(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    public Set<String> subjects() {
        return Collections.unmodifiableSet(new TreeSet<>(subjects.keySet()));
    }

    public boolean knows(String subject) {
        return subjects.containsKey(subject);
    }

    public String version() {
        return version;
    }

    /** How many pictures fit a subject; every picture fits one the map does not know. */
    public int matching(String subject) {
        return (int) pictures.stream().filter(p -> fits(p, subject)).count();
    }

    /**
     * A picture that fits {@code subject} and is not in {@code used}; when none is left, any unused picture; empty
     * when every picture is used. The pool is small, so a subject may run out [assumption].
     */
    public Optional<Picture> pick(String subject, Set<String> used, RandomGenerator draw) {
        List<Picture> fitting = new ArrayList<>();
        List<Picture> unused = new ArrayList<>();
        for (Picture p : pictures) {
            if (!used.contains(p.id())) {
                unused.add(p);
                if (fits(p, subject)) {
                    fitting.add(p);
                }
            }
        }
        List<Picture> from = fitting.isEmpty() ? unused : fitting;
        return from.isEmpty() ? Optional.empty() : Optional.of(from.get(draw.nextInt(from.size())));
    }

    /** True when the picture is one of the classes of the subject, or the subject takes any picture. */
    public boolean fits(Picture p, String subject) {
        Set<String> classes = subjects.getOrDefault(subject, Set.of());
        return classes.isEmpty() || p.classes().stream().anyMatch(classes::contains);
    }
}
