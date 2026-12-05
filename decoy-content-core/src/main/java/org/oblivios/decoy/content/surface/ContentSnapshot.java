// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/**
 * What the roll-forward reads back from the decoy's own stores: the time zone of the phone, the time of the latest
 * event and the contacts that can be called. It holds no seed (the decoy keeps none), no profile (the persona never
 * lies in the decoy) and nothing of the owner.
 */
public record ContentSnapshot(ZoneId zone, Instant latestEvent, List<Callee> contacts) {
    /** A contact that has a number, as the phone knows it. */
    public record Callee(String id, boolean starred) {}

    public ContentSnapshot {
        contacts = List.copyOf(contacts);
    }
}
