// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import java.util.Objects;
import java.util.Set;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;

/** One line of a bundle; {@code presumes} are the facts the line itself needs beyond the bundle's. */
public record BundleLine(BundleKind kind, String text, Set<Fact> presumes) {
    public BundleLine {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        presumes = Bundle.ordered(presumes);
    }
}
