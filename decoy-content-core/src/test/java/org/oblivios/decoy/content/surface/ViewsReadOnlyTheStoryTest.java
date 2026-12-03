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
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A view reads the world and the chronicle: no {@code *Surface} names another view, another view's plan, another view's
 * record or the persona. What a view still reads of these stands in {@link #NOT_YET}; the list is exact, so that nothing
 * is added to it without being seen and nothing that is gone stays in it.
 */
class ViewsReadOnlyTheStoryTest {
    /** The records each view writes, by the class that makes them. */
    private static final Map<String, Set<String>> RECORDS = Map.ofEntries(
            Map.entry("PeopleSurface", Set.of("People", "Contact", "ContactNumber", "Call", "Voicemail", "SmsThread", "SmsMessage")),
            Map.entry("CalendarSurface", Set.of("CalEvent", "Alarm", "Note")),
            Map.entry("MediaSurface", Set.of("MediaItem")),
            Map.entry("MailSurface", Set.of("MailMessage")),
            Map.entry("BrowserSurface", Set.of("Visit", "Cookie", "Bookmark")),
            Map.entry("VaultSurface", Set.of("VaultEntry")),
            Map.entry("NetworkSurface", Set.of("WifiNetwork", "BluetoothPair")),
            Map.entry("AppsSurface", Set.of("AppEntry")),
            Map.entry("UsageSurface", Set.of("UsageSession")),
            Map.entry("TracesSurface", Set.of("NotificationRecord")));

    private static final Pattern NAME = Pattern.compile("\\b([A-Z]\\w*(?:Surface|Plan)|Persona|"
            + RECORDS.values().stream().flatMap(Set::stream).sorted().collect(Collectors.joining("|")) + ")\\b");

    /**
     * The views that take what another view made, each an input of its {@code generate}, and accepted as such: the
     * birthdays come from the saved contacts, the device settings from the people, and the trail of apps from the calls,
     * the messages, the pages and the photos, which hold the moment of each action.
     */
    private static final Map<String, Set<String>> NOT_YET = Map.of("CalendarSurface", Set.of("Contact", "People"),
            "DeviceSurface", Set.of("People", "SmsMessage", "SmsThread"),
            "UsageSurface", Set.of("Call", "MediaItem", "SmsMessage", "SmsThread", "Visit"));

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
                if (!m.group(1).equals(own) && !m.group(1).equals(plan) && !RECORDS.getOrDefault(own, Set.of()).contains(m.group(1))) {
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
