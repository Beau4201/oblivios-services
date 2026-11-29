// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/**
 * A saved network. {@code placeId} is the place of the world it belongs to; the origin is that place for a home
 * network and the event of the first visit for a venue's. The platform keeps no other field of the saved network
 * that a view could make true.
 */
public record WifiNetwork(String ssid, String placeId, Security security, boolean hidden, Instant savedAt,
        Instant lastConnected, Origin origin) implements Sourced {
    public enum Security { OPEN, WPA2, WPA3, ENTERPRISE }

    public WifiNetwork {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(ssid, "ssid");
        Objects.requireNonNull(placeId, "placeId");
        Objects.requireNonNull(security, "security");
        if (lastConnected.isBefore(savedAt)) {
            throw new IllegalArgumentException("a network last connected before it was saved: " + ssid);
        }
    }
}
