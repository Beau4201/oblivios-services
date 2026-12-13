// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.util.List;
import org.oblivios.decoy.content.check.OriginRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PlanStory;
import org.oblivios.decoy.content.check.Violation;

/**
 * {@code R-SLOT}: a message of a thread holds a slot that was not filled.
 */
public final class RSlot implements OriginRule {
    @Override
    public String id() {
        return "R-SLOT";
    }

    @Override
    public void check(PhoneViews v, PlanStory story, List<Violation> out) {
        v.people().threads().stream().flatMap(t -> t.messages().stream()).forEach(m -> {
            if (m.body().contains("{")) {
                out.add(new Violation(id(), "message at " + m.at() + " holds a slot that was not filled: " + m.body()));
            }
        });
    }
}
