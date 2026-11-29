// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/**
 * A paired accessory. The address is universally administered: the first three octets are a prefix of the product's
 * maker, read at the IEEE listing, and the last three are drawn, so it is no address of a real device.
 */
public record BluetoothPair(String name, String address, int deviceClass, Instant pairedAt, Origin origin) implements Sourced {
    public BluetoothPair {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(address, "address");
    }
}
