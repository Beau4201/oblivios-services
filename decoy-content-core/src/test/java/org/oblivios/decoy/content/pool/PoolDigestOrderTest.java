// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.Month;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.chronicle.DayKind;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;

/**
 * The digest of a pool is made from the text of its records, so a set a record holds has to be read in one order in every
 * JVM: {@code Set.copyOf} orders by identity hash, which differs between runs (G-REPRO, engineering notes). Each test
 * gives a record a hash set of every value of the enum and requires the order of the enum back; a copy that shuffles
 * passes by chance only once in n factorial.
 */
class PoolDigestOrderTest {
    @Test
    void theFactsOfAConversationComeInTheOrderOfTheEnum() {
        PoolConversation c = new PoolConversation("id", "situation", "nl", null, List.of(), List.of(),
                new HashSet<>(EnumSet.allOf(Fact.class)), "", List.of());
        assertEquals(List.of(Fact.values()), new ArrayList<>(c.requires()));
    }

    @Test
    void theKindsWeekdaysAndMonthsOfADayNoteComeInTheOrderOfTheEnum() {
        DayNote n = new DayNote(0, new HashSet<>(EnumSet.allOf(DayKind.class)), new HashSet<>(EnumSet.allOf(DayOfWeek.class)),
                new HashSet<>(EnumSet.allOf(Month.class)));
        assertEquals(List.of(DayKind.values()), new ArrayList<>(n.kinds()));
        assertEquals(List.of(DayOfWeek.values()), new ArrayList<>(n.weekdays()));
        assertEquals(List.of(Month.values()), new ArrayList<>(n.months()));
    }

    @Test
    void whatAnEventNoteLeavesComesInTheOrderOfTheEnum() {
        EventNote n = new EventNote(0, "e", EventKind.MEETUP, List.of("A"), 'A', null, 0, LocalTime.NOON, null,
                new HashSet<>(EnumSet.allOf(Trace.class)));
        assertEquals(List.of(Trace.values()), new ArrayList<>(n.leaves()));
    }

    @Test
    void aCopyEqualsTheSetItWasMadeFrom() {
        PoolConversation c = new PoolConversation("id", "situation", "nl", null, List.of(), List.of(),
                EnumSet.of(Fact.DOG, Fact.CAT), "", List.of());
        assertEquals(EnumSet.of(Fact.CAT, Fact.DOG), c.requires());
    }
}
