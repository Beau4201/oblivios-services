// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.time.DayOfWeek;
import java.time.Month;
import java.util.Set;
import org.oblivios.decoy.content.chronicle.DayKind;

/** The kind of day the conversation needs, and the weekdays and months it may fall in (empty: any). */
public record DayNote(int message, Set<DayKind> kinds, Set<DayOfWeek> weekdays, Set<Month> months) implements Annotation {
    public DayNote {
        kinds = EnumSets.copy(kinds, DayKind.class);
        weekdays = EnumSets.copy(weekdays, DayOfWeek.class);
        months = EnumSets.copy(months, Month.class);
    }
}
