// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A view reads the world and the chronicle: no {@code *Surface} names another view, another view's plan, the persona or
 * the persona beyond its language. What a view still reads of these stands in {@link #NOT_YET}, which a view task shortens; the list is
 * exact, so that nothing is added to it and nothing that is gone stays in it.
 */
class ViewsReadOnlyTheStoryTest {
    private static final Pattern NAME = Pattern.compile("\\b([A-Z]\\w*(?:Surface|Plan)|Persona)\\b");

    // PeopleSurface reads the persona for its language, which the world does not hold
    private static final Map<String, Set<String>> NOT_YET = Map.of("BrowserSurface", Set.of("Persona"),
            "CalendarSurface", Set.of("Persona"), "DeviceSurface", Set.of("Persona"), "MailSurface", Set.of("Persona"),
            "NetworkSurface", Set.of("Persona"), "PeopleSurface", Set.of("Persona"));

    @Test
    void surfacesImportNoOtherView() throws IOException {
        Path dir = Path.of("src/main/java/org/oblivios/decoy/content/surface");
        List<Path> surfaces;
        try (Stream<Path> files = Files.list(dir)) {
            surfaces = files.filter(f -> f.getFileName().toString().endsWith("Surface.java")).sorted().toList();
        }
        Map<String, Set<String>> found = new TreeMap<>();
        for (Path file : surfaces) {
            String own = file.getFileName().toString().replace(".java", "");
            String plan = own.replace("Surface", "Plan");
            // comments name other views without reading them
            String code = Files.readString(file).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "");
            Matcher m = NAME.matcher(code);
            while (m.find()) {
                if (!m.group(1).equals(own) && !m.group(1).equals(plan)) {
                    found.computeIfAbsent(own, k -> new TreeSet<>()).add(m.group(1));
                }
            }
        }
        assertEquals(new TreeMap<>(NOT_YET), found);
    }

    /** The world and the chronicle are the one frame of the story (plan Task 22): the timeline and its place are gone. */
    @Test
    void theTimelineAndItsPlaceAreGone() {
        for (String name : List.of("Timeline", "Place")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName("org.oblivios.decoy.content.story." + name), name);
        }
    }
}
