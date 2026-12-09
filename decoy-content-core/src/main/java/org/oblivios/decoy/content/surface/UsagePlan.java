// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Sessions of the retained window (28 days), the last time each package was used and the interval files that a restore
 * of the old phone holds (ADR-434).
 */
public record UsagePlan(List<UsageSession> sessions, Map<String, Instant> lastUsed, UsageRestore restore) {
    /** A plan with no restore: the sessions alone. */
    public UsagePlan(List<UsageSession> sessions, Map<String, Instant> lastUsed) {
        this(sessions, lastUsed, new UsageRestore(List.of()));
    }
}
