// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.PlanStory;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.world.WorldPerson;

/** The people of a world whose given name was drawn from the name data: the rules about that data judge only them. */
final class DrawnNames {
    private DrawnNames() {}

    static List<WorldPerson> of(PlanStory story) {
        Persona p = story.persona();
        Set<String> children = p.children().stream().map(c -> c.givenName().trim()).collect(Collectors.toSet());
        Set<String> siblings = p.siblings().stream().map(s -> s.calledAs().trim()).collect(Collectors.toSet());
        // an answered name is exempt on the child or the sibling it was answered for, on no one else who bears it
        return story.world().people().stream()
                .filter(w -> !(w.relation() == Relation.CHILD && children.contains(w.given())
                        || w.relation() == Relation.SIBLING && siblings.contains(w.given())))
                .toList();
    }
}
