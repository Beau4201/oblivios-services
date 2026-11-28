// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PopulationRule;
import org.oblivios.decoy.content.check.Violation;

/**
 * {@code N-RHYTHM}: for fewer than {@value #MUST_KEEP_PERCENT} percent of the personas, the hours of the calls and
 * messages of the first half of their time are closer to those of the second half than to those of the median other
 * persona, by the Jensen-Shannon distance (generation design; the measure of the persistence study). Service texts are
 * not counted: the persona does not choose their hour.
 */
public final class NRhythm implements PopulationRule {
    static final int MIN_PERSONAS = 5;
    static final int MIN_EVENTS = 50;
    static final int MUST_KEEP_PERCENT = 80;

    @Override
    public String id() {
        return "N-RHYTHM";
    }

    @Override
    public void check(List<PhoneViews> plans, List<Persona> personas, List<Violation> out) {
        List<double[]> first = new ArrayList<>();
        List<double[]> second = new ArrayList<>();
        for (int i = 0; i < plans.size(); i++) {
            List<Instant> times = CallStats.callsAndMessages(plans.get(i));
            if (times.size() < MIN_EVENTS) {
                continue;
            }
            ZoneId zone = personas.get(i).inputs().zone();
            times.sort(null);
            long start = times.get(0).getEpochSecond();
            Instant middle = Instant.ofEpochSecond(start + (times.get(times.size() - 1).getEpochSecond() - start) / 2);
            first.add(hours(times.stream().filter(t -> t.isBefore(middle)).toList(), zone));
            second.add(hours(times.stream().filter(t -> !t.isBefore(middle)).toList(), zone));
        }
        int n = first.size();
        if (n < MIN_PERSONAS) {
            return;
        }
        int keep = 0;
        for (int i = 0; i < n; i++) {
            double[] others = new double[n - 1];
            for (int j = 0, k = 0; j < n; j++) {
                if (j != i) {
                    others[k++] = distance(first.get(i), second.get(j));
                }
            }
            keep += distance(first.get(i), second.get(i)) < CallStats.percentile(others, 0.5) ? 1 : 0;
        }
        if (100 * keep < MUST_KEEP_PERCENT * n) {
            out.add(new Violation(id(), "only " + keep + " of " + n + " personas keep their own hours from one half to the other"));
        }
    }

    private static double[] hours(List<Instant> times, ZoneId zone) {
        double[] out = new double[24];
        times.forEach(t -> out[t.atZone(zone).getHour()] += 1.0 / times.size());
        return out;
    }

    private static double distance(double[] a, double[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            double middle = (a[i] + b[i]) / 2;
            sum += part(a[i], middle) + part(b[i], middle);
        }
        return Math.sqrt(Math.max(0, sum / 2));
    }

    private static double part(double p, double middle) {
        return p == 0 ? 0 : p * Math.log(p / middle);
    }
}
