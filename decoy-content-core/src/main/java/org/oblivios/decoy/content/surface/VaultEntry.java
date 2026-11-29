// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/**
 * A saved login of the decoy vault: the account of a site or an app that the story uses. The user name is the decoy's
 * own mail address where the account signs in with mail; the password works nowhere.
 */
public record VaultEntry(String domain, String username, String password, Instant created, Origin origin) implements Sourced {
    public VaultEntry {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(password, "password");
        Objects.requireNonNull(created, "created");
    }
}
