// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.util.List;
import org.oblivios.decoy.content.check.OriginRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PlanStory;
import org.oblivios.decoy.content.check.Violation;

/** {@code R-REQUIRES}: a conversation presumes a fact the persona does not have. */
public final class RRequires implements OriginRule {
    @Override
    public String id() {
        return "R-REQUIRES";
    }

    @Override
    public void check(PhoneViews v, PlanStory story, List<Violation> out) {
        story.conversations().forEach(c -> {
            if (!story.persona().facts().containsAll(c.requires())) {
                out.add(new Violation(id(), "conversation " + c.poolId() + " presumes " + c.requires() + ", and the persona does not have all of it"));
            }
        });
    }
}
