// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.List;

/** A one-to-one thread as the phone holds it: its contact, the time of its latest message and its texts. */
public record ThreadSeen(String contactId, Instant latest, List<String> bodies) {
    public ThreadSeen {
        bodies = List.copyOf(bodies);
    }
}
