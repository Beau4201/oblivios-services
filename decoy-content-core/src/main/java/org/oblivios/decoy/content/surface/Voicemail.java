// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/** A message left after a missed call; its origin is the event of that call. */
public record Voicemail(String fromNumber, Instant at, int seconds, Origin origin) implements Sourced {
    public Voicemail {
        Objects.requireNonNull(origin, "origin");
    }
}
