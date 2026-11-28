// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import java.util.Comparator;
import java.util.List;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;

/** The one bundle of a decoy: of its language, gender and age, with every fact its writer has (ADR-340). */
public final class BundlePicker {
    private BundlePicker() {}

    public static Bundle pick(List<Bundle> all, Persona p, Draws draws) {
        int age = p.age();
        List<Bundle> fitting = all.stream()
                .filter(b -> b.lang().equals(p.language()) && b.gender() == p.gender()
                        && b.ageMin() <= age && age <= b.ageMax()
                        && p.facts().containsAll(b.requires()))
                .sorted(Comparator.comparing(Bundle::id)) // the order of the files must not decide
                .toList();
        if (fitting.isEmpty()) {
            throw new IllegalArgumentException(
                    "no writer bundle fits language " + p.language() + ", " + p.gender() + ", age " + age);
        }
        return fitting.get(draws.stream("bundle").nextInt(fitting.size()));
    }
}
