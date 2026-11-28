// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.SmsThread;

/** What the rules over many phones count in a call log. */
final class CallStats {
    private CallStats() {}

    /** The calls with each contact, the most called first. */
    static int[] perContact(PhoneViews v) {
        Set<String> saved = new HashSet<>();
        v.people().contacts().forEach(c -> saved.add(c.number()));
        Map<String, Integer> counts = new HashMap<>();
        for (Call c : v.people().calls()) {
            if (saved.contains(c.number())) {
                counts.merge(c.number(), 1, Integer::sum);
            }
        }
        int[] sorted = counts.values().stream().mapToInt(Integer::intValue).sorted().toArray();
        for (int i = 0; i < sorted.length / 2; i++) {
            int swap = sorted[i];
            sorted[i] = sorted[sorted.length - 1 - i];
            sorted[sorted.length - 1 - i] = swap;
        }
        return sorted;
    }

    /** When the phone's calls and the messages of its personal threads happened; service texts are not the persona's. */
    static List<Instant> callsAndMessages(PhoneViews v) {
        List<Instant> times = new ArrayList<>();
        v.people().calls().forEach(c -> times.add(c.at()));
        for (SmsThread t : v.people().threads()) {
            if (t.senderKind() == null) {
                t.messages().forEach(m -> times.add(m.at()));
            }
        }
        return times;
    }

    /** The value that {@code share} of the values do not pass. */
    static double percentile(double[] values, double share) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        return sorted[(int) Math.ceil(share * sorted.length) - 1];
    }

    static double mean(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }
}
