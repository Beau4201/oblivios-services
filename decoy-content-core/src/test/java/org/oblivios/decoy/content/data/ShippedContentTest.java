// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.chronicle.DayKind;
import org.oblivios.decoy.content.pool.Annotation;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.pool.DayNote;
import org.oblivios.decoy.content.pool.EntryNote;
import org.oblivios.decoy.content.pool.EventNote;
import org.oblivios.decoy.content.pool.NeedNote;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.pool.TimeNote;

/** The pool and the writer bundles that an image carries read from the library's own resources. */
class ShippedContentTest {
    /** Skipped only where the private checkout is absent; where it is present a missing file fails. */
    private static void needsPrivateContent() {
        assumeTrue(Files.isDirectory(Path.of("../../oblivios-foundation/tools/decoy-pool")), "no private content here");
    }

    @Test
    void nlPoolReadsWithoutError() {
        needsPrivateContent();
        assertEquals(437, ShippedContent.pool("nl").size());
    }

    /** A day note and a weekday need that exclude every start day make a conversation that no phone can hold. */
    @Test
    void everyConversationOfThePoolHasAStartDayThatItsNotesAllow() {
        needsPrivateContent();
        List<String> never = ShippedContent.pool("nl").stream()
                .filter(c -> IntStream.range(0, 7).noneMatch(start -> allows(c, start)))
                .map(PoolConversation::id).toList();
        assertEquals(List.of(), never);
    }

    /** A weekday that a message names is the one its day falls on, whatever start day the notes allow. */
    @Test
    void aNamedWeekdayIsTheDayItsNoteCountsTo() {
        needsPrivateContent();
        List<String> wrong = new ArrayList<>();
        for (PoolConversation c : ShippedContent.pool("nl")) {
            for (Annotation a : c.annotations()) {
                if (!(a instanceof TimeNote t)) {
                    continue;
                }
                for (int i = 0; i < 7; i++) {
                    if (!t.phrase().toLowerCase(Locale.ROOT).contains(DUTCH_WEEKDAYS.get(i))) {
                        continue;
                    }
                    int named = i;
                    int counted = c.messages().get(t.message() - 1).day() + t.dayOffset();
                    if (IntStream.range(0, 7).anyMatch(start -> allows(c, start) && Math.floorMod(start + counted, 7) != named)) {
                        wrong.add(c.id() + " @" + t.message() + " " + t.phrase());
                    }
                }
            }
        }
        assertEquals(List.of(), wrong);
    }

    /**
     * A day note says on which day its message is sent, not the day the message talks about: "zaterdag?" sent on a
     * Saturday puts the meeting on another day than the one it names. Read one by one, these name their own day rightly:
     * a week or more ahead ("zaterdag over twee weken"), or a question about today ("is het dinsdag").
     */
    @Test
    void noDayNotePinsAMessageToTheWeekdayItTalksAbout() {
        needsPrivateContent();
        Set<String> rightly = Set.of("nl-3-22", "nl-3-89", "nl-3-199", "nl-3-249", "nl-3-252", "nl-3-378", "nl-4-27",
                "nl-5-4", "nl-8-4", "nl-56-50", "nl-56-55");
        List<String> wrong = new ArrayList<>();
        for (PoolConversation c : ShippedContent.pool("nl")) {
            for (Annotation a : c.annotations()) {
                if (a instanceof DayNote n && !rightly.contains(c.id())) {
                    String text = c.messages().get(n.message() - 1).text().toLowerCase(Locale.ROOT);
                    if (n.weekdays().stream().anyMatch(d -> text.contains(DUTCH_WEEKDAYS.get(d.getValue() - 1)))) {
                        wrong.add(c.id() + " @" + n.message());
                    }
                }
            }
        }
        assertEquals(List.of(), wrong);
    }

    private static final List<String> DUTCH_WEEKDAYS =
            List.of("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag");

    /** {@code start} is the weekday of the conversation's first day, 0 for Monday; only the weekdays are judged. */
    private static boolean allows(PoolConversation c, int start) {
        for (Annotation a : c.annotations()) {
            if (a instanceof DayNote n) {
                DayOfWeek day = DayOfWeek.of((start + c.messages().get(n.message() - 1).day()) % 7 + 1);
                boolean weekend = day.getValue() >= DayOfWeek.SATURDAY.getValue();
                if (!n.weekdays().isEmpty() && !n.weekdays().contains(day)
                        || !n.kinds().isEmpty() && n.kinds().stream().allMatch(k -> k == DayKind.WEEKEND && !weekend
                                || k == DayKind.SCHOOL_DAY && weekend)) {
                    return false;
                }
            } else if (a instanceof NeedNote n && n.kind() == NeedNote.Kind.WEEKDAY) {
                DayOfWeek day = DayOfWeek.of(
                        Math.floorMod(start + c.messages().get(n.message() - 1).day() + n.dayOffset(), 7) + 1);
                if (!day.name().startsWith(n.value())) {
                    return false;
                }
            }
        }
        return true;
    }

    /** An appointment of the owner of the phone that a conversation makes has a title to stand in the calendar with. */
    @Test
    void everyAppointmentOfTheOwnerThatAConversationMakesHasATitle() {
        needsPrivateContent();
        List<String> missing = new ArrayList<>();
        for (PoolConversation c : ShippedContent.pool("nl")) {
            Set<String> titled = new HashSet<>();
            Set<String> events = new HashSet<>();
            for (Annotation a : c.annotations()) {
                if (a instanceof EntryNote n) {
                    titled.add(n.event());
                } else if (a instanceof EventNote e) {
                    events.add(e.id());
                }
            }
            assertTrue(events.containsAll(titled), c.id() + " titles an event it does not have");
            for (Annotation a : c.annotations()) {
                if (a instanceof EventNote e && e.at() != null && e.who().contains("A") && e.leaves().contains(Trace.CALENDAR)
                        && !titled.contains(e.id())) {
                    missing.add(c.id() + " " + e.id() + " " + e.kind() + " @" + e.message() + " : "
                            + c.messages().get(e.message() - 1).text());
                }
            }
        }
        assertEquals(List.of(), missing);
    }

    /** Every exchange the roll-forward may write passes its gate: reading refuses the file on one that does not. */
    @Test
    void theExchangesAfterTheSetUpAreShipped() {
        assertEquals(114, ShippedContent.later("nl").size());
    }

    @Test
    void nlBundlesReadWithoutError() {
        needsPrivateContent();
        assertFalse(ShippedContent.bundles("nl").isEmpty());
    }

    @Test
    void unknownLanguageThrows() {
        assertThrows(IllegalStateException.class, () -> ShippedContent.pool("xx"));
        assertThrows(IllegalStateException.class, () -> ShippedContent.bundles("xx"));
    }
}
