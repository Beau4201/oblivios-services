// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;

/**
 * One note; {@code task} makes it a list of things to tick off. {@code presumes} are the facts of the persona that the
 * text presumes, tagged by the line it was written from (F-PRESUMES).
 */
public record Note(String text, Instant created, Instant edited, boolean task, Set<Fact> presumes, Origin origin)
        implements Sourced {
    public Note {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(created, "created");
        Objects.requireNonNull(edited, "edited");
        if (edited.isBefore(created)) {
            throw new IllegalArgumentException("note: edited before it was created");
        }
        presumes = Set.copyOf(presumes.isEmpty() ? EnumSet.noneOf(Fact.class) : EnumSet.copyOf(presumes));
    }
}
