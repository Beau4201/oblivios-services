// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;

/**
 * An event that the talk plans or reports. {@code who} holds side letters and role names; {@code by} is a side letter, or
 * {@code '\0'} when none is named; {@code where}, {@code at} and {@code until} are null when absent; {@code leaves} is what
 * the event leaves on the phone.
 */
public record EventNote(int message, String id, EventKind kind, List<String> who, char by, String where, int dayOffset, LocalTime at,
        LocalTime until, Set<Trace> leaves) implements Annotation {
    public EventNote {
        who = List.copyOf(who);
        leaves = EnumSets.copy(leaves, Trace.class);
    }
}
