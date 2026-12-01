// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.world;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.ActivityAnswer;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;

/**
 * The one bank, operator and supermarket of the life, and the name of the home network. {@code energy},
 * {@code insurer} and {@code workSsid} are empty until a source gives their names (ADR-336). The rest is what the
 * views read of the persona's answers, so that no view takes the persona (plan Task 22): the languages, the first of
 * which is the language of the phone, the facts that the answers give, the interests and the weekly activities.
 */
public record StandingChoices(String bank, String operator, String supermarket, String energy, String insurer,
        String homeSsid, String workSsid, List<String> languages, Set<Fact> facts, Set<String> interests,
        List<ActivityAnswer> activities, Origin origin) {
    public StandingChoices {
        Objects.requireNonNull(origin, "origin");
        languages = List.copyOf(languages);
        // a copy that keeps the order it was given: the facts are read in the order of the enum, and Set.copyOf would shuffle it
        facts = Collections.unmodifiableSet(new LinkedHashSet<>(facts));
        interests = Collections.unmodifiableSet(new LinkedHashSet<>(interests));
        activities = List.copyOf(activities);
    }

    /** The language of the phone. */
    public String language() {
        return languages.get(0);
    }
}
