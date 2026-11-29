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
 * One visit of the browser history: an address of a form the site shows, the title that page has, and how long the page
 * stayed open. {@code presumes} are the facts of the persona that the words of a search presume (F-PRESUMES).
 */
public record Visit(String domain, String url, String title, Instant at, Transition transition, int seconds, Set<Fact> presumes,
        Origin origin) implements Sourced {
    /** How the visit began, as the browser records it. */
    public enum Transition { TYPED, LINK, RELOAD, BOOKMARK, REDIRECT, GENERATED }

    public Visit {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(transition, "transition");
        if (seconds < 0) {
            throw new IllegalArgumentException("visit: a negative time on the page");
        }
        presumes = Set.copyOf(presumes.isEmpty() ? EnumSet.noneOf(Fact.class) : EnumSet.copyOf(presumes));
    }
}
