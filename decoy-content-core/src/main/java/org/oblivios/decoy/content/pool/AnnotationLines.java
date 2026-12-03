// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.time.LocalTime;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.oblivios.decoy.content.chronicle.Trace;

/** An annotation as the line of a format 2 file that {@link PoolReader} reads back to the same annotation. */
public final class AnnotationLines {
    private AnnotationLines() {}

    public static String of(Annotation a) {
        String head = "@" + a.message() + " ";
        if (a instanceof TimeNote t) {
            return head + "time \"" + t.phrase() + "\" day=" + offset(t.dayOffset()) + opt(" at=", t.at());
        } else if (a instanceof DayNote d) {
            return head + "days kind=" + names(d.kinds().stream().map(Enum::name)) + (d.weekdays().isEmpty() ? ""
                    : " weekdays=" + names(d.weekdays().stream().map(w -> w.name().substring(0, 3))))
                    + (d.months().isEmpty() ? "" : " months=" + names(d.months().stream().map(m -> String.valueOf(m.getValue()))));
        } else if (a instanceof PresenceNote p) {
            return head + "presence " + p.side() + " where=" + p.where() + " day=" + offset(p.dayOffset()) + opt(" from=", p.from())
                    + opt(" until=", p.until());
        } else if (a instanceof EventNote e) {
            return head + "event " + e.id() + " " + e.kind() + (e.who().isEmpty() ? "" : " who=" + String.join(",", e.who()))
                    + (e.by() == '\0' ? "" : " by=" + e.by()) + (e.where() == null ? "" : " where=" + e.where())
                    + " day=" + offset(e.dayOffset()) + opt(" at=", e.at()) + opt(" until=", e.until())
                    + (e.leaves().isEmpty() ? "" : " leaves=" + names(e.leaves().stream().map(AnnotationLines::word)));
        } else if (a instanceof RoleNote r) {
            return head + "role " + r.slot() + "=" + r.role();
        } else if (a instanceof ChangeNote c) {
            return head + "change " + c.kind() + " who=" + c.who();
        } else if (a instanceof MoneyNote m) {
            return head + "money slot=AMOUNT value=" + m.value() + " from=" + m.from() + " to=" + m.to();
        } else if (a instanceof NeedNote n) {
            return head + "needs " + n.kind().name().toLowerCase(java.util.Locale.ROOT) + "=" + n.value()
                    + (n.event() == null ? "" : " event=" + n.event())
                    + (n.kind() == NeedNote.Kind.WEEKDAY ? " day=" + offset(n.dayOffset()) : "");
        }
        MediaNote m = (MediaNote) a;
        return head + "media " + m.kind() + " by=" + m.by() + (m.event() == null ? "" : " event=" + m.event());
    }

    private static String offset(int days) {
        return days >= 0 ? "+" + days : String.valueOf(days);
    }

    private static String opt(String key, LocalTime time) {
        return time == null ? "" : key + String.format(java.util.Locale.ROOT, "%02d:%02d", time.getHour(), time.getMinute());
    }

    /** Sorted, so that the same annotation always gives the same line. */
    private static String names(Stream<String> names) {
        return names.sorted().collect(Collectors.joining(","));
    }

    /** The word of the {@code leaves=} list for a trace, the inverse of the reader. */
    private static String word(Trace t) {
        return switch (t) {
            case PAYMENT_SMS -> "PAYMENT";
            case CALENDAR -> "APPOINTMENT";
            case PARCEL_SMS -> "PARCEL";
            default -> t.name();
        };
    }
}
