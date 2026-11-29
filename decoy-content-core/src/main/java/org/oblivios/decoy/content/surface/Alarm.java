// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;

/**
 * One alarm; no day makes it ring once. {@code label} is empty where the alarm has none; {@code presumes} are the facts
 * of the persona that the label presumes.
 */
public record Alarm(LocalTime time, Set<DayOfWeek> days, boolean enabled, String label, Set<Fact> presumes, Origin origin)
        implements Sourced {
    public Alarm {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(label, "label");
        days = Set.copyOf(days.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(days));
        presumes = Set.copyOf(presumes.isEmpty() ? EnumSet.noneOf(Fact.class) : EnumSet.copyOf(presumes));
    }
}
