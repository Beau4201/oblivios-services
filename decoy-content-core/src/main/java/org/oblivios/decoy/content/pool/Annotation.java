// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.Set;

/**
 * A fact that a pool conversation (format version 2) states about one of its messages: when a phrase points, what the day
 * is, where a side is, an event that the talk plans or reports, who a name is, a change of life, an amount, a medium.
 * {@code message} is the 1-based index of the message the note comes from.
 */
public sealed interface Annotation permits TimeNote, DayNote, PresenceNote, EventNote, RoleNote, ChangeNote, MoneyNote, MediaNote,
        NeedNote, EntryNote {
    /** The places a note may name. */
    Set<String> PLACES = Set.of("HOME", "WORK", "SCHOOL", "CAFE", "SHOP", "SUPERMARKET", "SPORT", "FAMILY_HOME", "TRAVEL", "OUT");

    /** The changes of life a note may name. */
    Set<String> CHANGES = Set.of("NEW_JOB", "LOST_JOB", "MOVE", "BREAK_UP", "BIRTH", "DEATH");

    int message();
}
