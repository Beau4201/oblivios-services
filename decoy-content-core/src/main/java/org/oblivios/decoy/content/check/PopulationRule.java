// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check;

import java.util.List;
import org.oblivios.decoy.content.Persona;

/** A rule over many plans: a value that a population of decoys shares, or a spread it lacks. */
public interface PopulationRule {
    String id();

    /** {@code personas} holds the persona of each plan, in the order of {@code plans}. */
    void check(List<PhoneViews> plans, List<Persona> personas, List<Violation> out);
}
