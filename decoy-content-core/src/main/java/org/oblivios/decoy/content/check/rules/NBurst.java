// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PopulationRule;
import org.oblivios.decoy.content.check.Violation;

/**
 * {@code N-BURST}: the gaps between a phone's calls and messages are no burstier than those of the same number of
 * instants drawn independently from the phone's own weekdays and hours, measured against the 95th percentile of
 * {@value #DRAWS} such draws (generation design). Each phone is judged by itself.
 */
public final class NBurst implements PopulationRule {
    static final int MIN_EVENTS = 50;
    static final int DRAWS = 100;

    @Override
    public String id() {
        return "N-BURST";
    }

    @Override
    public void check(List<PhoneViews> plans, List<Persona> personas, List<Violation> out) {
        for (int i = 0; i < plans.size(); i++) {
            long[] found = CallStats.callsAndMessages(plans.get(i)).stream().mapToLong(Instant::toEpochMilli).sorted()
                    .toArray();
            if (found.length < MIN_EVENTS) {
                continue;
            }
            double own = burstiness(found);
            double limit = CallStats.percentile(independent(found, personas.get(i).inputs().zone()), 0.95);
            if (own <= limit) {
                out.add(new Violation(id(), String.format(Locale.ROOT,
                        "the %d calls and messages of a phone have a burstiness of %.3f, no more than the %.3f of independent instants",
                        found.length, own, limit)));
            }
        }
    }

    /** The burstiness of draws of as many instants over the same days, by the phone's share of each weekday and hour. */
    private static double[] independent(long[] found, ZoneId zone) {
        double[] weekday = new double[7];
        double[] hour = new double[24];
        for (long millis : found) {
            var at = Instant.ofEpochMilli(millis).atZone(zone);
            weekday[at.getDayOfWeek().ordinal()]++;
            hour[at.getHour()]++;
        }
        List<LocalDate> days = new ArrayList<>(LocalDate.ofInstant(Instant.ofEpochMilli(found[0]), zone)
                .datesUntil(LocalDate.ofInstant(Instant.ofEpochMilli(found[found.length - 1]), zone).plusDays(1)).toList());
        double[] upTo = new double[days.size()];
        double sum = 0;
        for (int i = 0; i < upTo.length; i++) {
            sum += weekday[days.get(i).getDayOfWeek().ordinal()];
            upTo[i] = sum;
        }
        // the rule draws from a fixed seed, so one phone is always judged alike
        SplittableRandom r = new SplittableRandom(found.length);
        double[] out = new double[DRAWS];
        for (int d = 0; d < DRAWS; d++) {
            long[] drawn = new long[found.length];
            for (int n = 0; n < drawn.length; n++) {
                LocalDate day = days.get(pick(upTo, r));
                drawn[n] = day.atTime(pickByWeight(hour, r), 0).atZone(zone).toInstant().toEpochMilli() + r.nextInt(3_600_000);
            }
            Arrays.sort(drawn);
            out[d] = burstiness(drawn);
        }
        return out;
    }

    private static int pick(double[] upTo, SplittableRandom r) {
        double roll = r.nextDouble() * upTo[upTo.length - 1];
        int i = 0;
        while (i < upTo.length - 1 && roll >= upTo[i]) {
            i++;
        }
        return i;
    }

    private static int pickByWeight(double[] weights, SplittableRandom r) {
        double[] upTo = weights.clone();
        for (int i = 1; i < upTo.length; i++) {
            upTo[i] += upTo[i - 1];
        }
        return pick(upTo, r);
    }

    /** (sd - mean) / (sd + mean) of the gaps: -1 for even gaps, 0 for independent ones, towards 1 for bursts. */
    private static double burstiness(long[] sorted) {
        double mean = (double) (sorted[sorted.length - 1] - sorted[0]) / (sorted.length - 1);
        double squares = 0;
        for (int i = 1; i < sorted.length; i++) {
            double off = sorted[i] - sorted[i - 1] - mean;
            squares += off * off;
        }
        double sd = Math.sqrt(squares / (sorted.length - 1));
        return sd + mean == 0 ? 0 : (sd - mean) / (sd + mean);
    }
}
