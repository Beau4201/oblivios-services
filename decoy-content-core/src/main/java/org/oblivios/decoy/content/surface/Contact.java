// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/**
 * A contact of the decoy: a view of a person of the world or of a practice, which its origin names. It holds nothing of
 * the story, and no picture: the platform draws a letter avatar for a contact without one (ADR-376). {@code company},
 * {@code title} and {@code note} are {@code null} where the story gives none, and {@code emails} is empty: no address is
 * invented (ADR-337). {@code group} is the contact group the persona's writer bundle names, or {@code null} (ADR-353);
 * {@code ringtone} is a ringtone of the build, or {@code null} for the phone's own. The account is the writer's.
 */
public record Contact(String id, String label, List<ContactNumber> numbers, List<String> emails, String company, String title,
        String note, boolean starred, String group, LocalDate birthday, String ringtone, Instant created, Instant changed,
        Origin origin) implements Sourced {
    public Contact {
        Objects.requireNonNull(origin, "origin");
        numbers = List.copyOf(numbers);
        emails = List.copyOf(emails);
    }
}
