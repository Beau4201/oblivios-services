// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/** A cookie a site sets that lives beyond the session, with the lifetime the site publishes; never a session cookie. */
public record Cookie(String domain, String name, Instant created, Instant expires, Origin origin) implements Sourced {
    public Cookie {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(created, "created");
        Objects.requireNonNull(expires, "expires");
        if (expires.isBefore(created)) {
            throw new IllegalArgumentException("cookie: expires before it was set");
        }
    }
}
