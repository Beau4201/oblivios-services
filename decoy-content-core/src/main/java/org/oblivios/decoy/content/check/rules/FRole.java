// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.util.ArrayList;
import java.util.List;
import org.oblivios.decoy.content.check.OriginRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PlanStory;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.pool.ConversationPlacer;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.world.WorldPerson;

/**
 * {@code F-ROLE}: a role that a conversation names ("my daughter", "my colleague") is filled with a person of the
 * world who does not hold it, or with nobody the world holds. It reads the cast that the placer recorded, so it judges
 * the placer's own choice of who answers to the role.
 */
public final class FRole implements OriginRule {
    @Override
    public String id() {
        return "F-ROLE";
    }

    @Override
    public void check(PhoneViews v, PlanStory story, List<Violation> out) {
        List<FilledConversation> all = new ArrayList<>(story.conversations());
        all.addAll(story.reserve());
        for (FilledConversation c : all) {
            c.cast().forEach((role, id) -> {
                WorldPerson who = story.world().person(id).orElse(null);
                if (who == null || !ConversationPlacer.holds(role, who)) {
                    out.add(new Violation(id(), "conversation " + c.poolId() + " names " + id + " as " + role + ", who does not hold the role"));
                }
            });
        }
    }
}
