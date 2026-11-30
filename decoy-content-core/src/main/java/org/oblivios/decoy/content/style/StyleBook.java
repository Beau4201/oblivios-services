// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.style;

import java.util.Map;

/**
 * How the persona writes, how it writes towards each contact, and how each contact writes, both by contact id: one style
 * for each person, and the persona has one style towards each of them.
 */
public record StyleBook(StyleVector persona, Map<String, StyleVector> personaTowards, Map<String, StyleVector> contacts) {
    public StyleBook {
        personaTowards = Map.copyOf(personaTowards);
        contacts = Map.copyOf(contacts);
    }
}
