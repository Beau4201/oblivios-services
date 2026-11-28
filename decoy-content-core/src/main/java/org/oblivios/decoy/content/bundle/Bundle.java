// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;

/** The short writing of one invented writer: {@code requires} are the facts the writer has (ADR-340). */
public record Bundle(String id, String lang, Gender gender, int ageMin, int ageMax, Set<Fact> requires,
        List<BundleLine> lines) {
    public Bundle {
        requires = ordered(requires);
        lines = List.copyOf(lines);
    }

    /** In the order of the enum: a plan records a digest of its bundle, so its text is the same in every run. */
    static Set<Fact> ordered(Set<Fact> facts) {
        EnumSet<Fact> out = EnumSet.noneOf(Fact.class);
        out.addAll(facts);
        return Collections.unmodifiableSet(out);
    }

    /** The lines of a kind that a persona with {@code facts} can show: it has all that the kind and the line presume. */
    public List<BundleLine> lines(BundleKind kind, Set<Fact> facts) {
        return lines.stream().filter(l -> l.kind() == kind && facts.containsAll(kind.requires())
                && facts.containsAll(l.presumes())).toList();
    }
}
