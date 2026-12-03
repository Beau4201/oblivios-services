// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.Texting;

/**
 * What of the persona the world does not hold and the placement still follows, as the picker did: how much it texts,
 * the interests that make a topic weigh three times, the facts a conversation may presume and the language it may mix in.
 * {@code interests} are in lower case; {@code mixLanguage} is null where the persona mixes none.
 */
public record Leanings(Texting texting, Set<String> interests, Set<Fact> facts, String mixLanguage) {
    /** No habit, no interest, no fact and no mix: what a placement without a persona follows. */
    public static final Leanings NONE = new Leanings(Texting.MEDIUM, Set.of(), Set.of(), null);

    public Leanings {
        interests = Set.copyOf(interests);
        facts = Set.copyOf(facts);
    }

    public static Leanings of(Persona p) {
        Set<String> interests = new HashSet<>();
        p.interests().forEach(i -> interests.add(i.toLowerCase(Locale.ROOT)));
        return new Leanings(p.texting(), interests, p.facts(), p.mixLanguage());
    }

    /** How many more or fewer conversations the persona's texting habit gives every contact; the factors are [assumption]. */
    double volume() {
        return texting == Texting.LOW ? 0.5 : texting == Texting.HIGH ? 1.6 : 1.0;
    }
}
