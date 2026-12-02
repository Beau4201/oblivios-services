// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PopulationRule;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;

/**
 * {@code N-SHARE}: over the personas, the mean share of the calls with contacts that go to the most called one leaves
 * 0.20 to 0.25, or that of the three most called leaves 0.40 to 0.48, or more than 10 percent of them leave their
 * gender's mean of the first share by more than two standard deviations (generation design, from the signature study;
 * that it holds beyond students is {@code [assumption]}).
 * shortcut: only the calls are counted, as the ranges above are those of calls; add the messages when a source gives
 * their share.
 */
public final class NShare implements PopulationRule {
    static final int MIN_PERSONAS = 10;
    static final int MIN_CALLS = 50;
    private static final int MIN_OF_A_GENDER = 5;

    @Override
    public String id() {
        return "N-SHARE";
    }

    @Override
    public void check(List<PhoneViews> plans, List<Persona> personas, List<Violation> out) {
        List<Double> top = new ArrayList<>();
        List<Double> three = new ArrayList<>();
        Map<Gender, List<Double>> byGender = new LinkedHashMap<>();
        for (int i = 0; i < plans.size(); i++) {
            int[] counts = CallStats.perContact(plans.get(i));
            double total = Arrays.stream(counts).sum();
            if (total < MIN_CALLS) {
                continue;
            }
            top.add(counts[0] / total);
            three.add(Arrays.stream(counts).limit(3).sum() / total);
            byGender.computeIfAbsent(personas.get(i).gender(), g -> new ArrayList<>()).add(counts[0] / total);
        }
        if (top.size() < MIN_PERSONAS) {
            return;
        }
        judge("the most called contact", CallStats.mean(top), 0.20, 0.25, out);
        judge("the three most called contacts", CallStats.mean(three), 0.40, 0.48, out);
        int outside = 0;
        int judged = 0;
        for (List<Double> shares : byGender.values()) {
            if (shares.size() < MIN_OF_A_GENDER) {
                continue;
            }
            double mean = CallStats.mean(shares);
            double sd = Math.sqrt(shares.stream().mapToDouble(s -> (s - mean) * (s - mean)).sum() / shares.size());
            outside += (int) shares.stream().filter(s -> Math.abs(s - mean) > 2 * sd).count();
            judged += shares.size();
        }
        if (10 * outside > judged) {
            out.add(new Violation(id(), outside + " of " + judged + " personas leave their gender's mean by two deviations"));
        }
    }

    private void judge(String what, double mean, double low, double high, List<Violation> out) {
        if (mean < low || mean > high) {
            out.add(new Violation(id(), String.format(Locale.ROOT, "%s get a mean share of %.3f of the calls, outside %.2f to %.2f",
                    what, mean, low, high)));
        }
    }
}
