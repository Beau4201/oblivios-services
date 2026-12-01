// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the pool gave one placement (plan Task 27): its size, how many conversations were eligible for the persona,
 * {@code ineligible} the others counted under the first check each failed ({@code format}, {@code language}, {@code
 * facts}, {@code mix}, {@code shape}, {@code gate}, {@code voice}, {@code slot}, {@code note}, {@code media}), and the
 * places of the threads that stayed empty. Groups are not in {@code demand}: their gap is in {@link Placed#unfilled()}.
 */
public record Supply(int pool, int eligible, Map<String, Integer> ineligible, List<Demand> demand) {
    public static final Supply NONE = new Supply(0, 0, Map.of(), List.of());

    public Supply {
        ineligible = Map.copyOf(new TreeMap<>(ineligible));
        demand = List.copyOf(demand);
    }
}
