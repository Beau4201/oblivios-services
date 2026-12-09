// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.List;

/** One interval file of the old phone: {@code type} is a constant of {@code UsageStatsManager}. */
public record RestoredInterval(int type, Instant begin, Instant end, List<PackageTotal> totals) {
    public static final int DAILY = 0;
    public static final int WEEKLY = 1;
    public static final int MONTHLY = 2;
    public static final int YEARLY = 3;
}
