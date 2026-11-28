// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/** One entry of the call log; {@code number} is empty where the other side did not show one. */
public record Call(String number, Instant at, int durationSeconds, CallType type, Presentation presentation, Origin origin)
        implements Sourced {
    /** Whether the network passed the number on, as the platform's call log keeps it. */
    public enum Presentation { ALLOWED, RESTRICTED, UNKNOWN }

    public Call {
        Objects.requireNonNull(origin, "origin");
    }
}
