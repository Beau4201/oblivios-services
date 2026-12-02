// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.List;
import java.util.Set;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;

/**
 * One generated conversation of the pool with its labels. {@code group} is {@code null} for a one-to-one
 * conversation; {@code mix} is the language mixed in, empty when none; {@code requires} the facts it presumes.
 * {@code format} is the format of the file it was read from (1, or 2 with {@code annotations}).
 */
public record PoolConversation(String id, String situation, String language, GroupKind group, List<PoolSide> sides,
        List<String> topics, Set<Fact> requires, String mix, List<PoolMessage> messages, int format, List<Annotation> annotations) {

    public PoolConversation {
        sides = List.copyOf(sides);
        topics = List.copyOf(topics);
        requires = EnumSets.copy(requires, Fact.class);
        messages = List.copyOf(messages);
        annotations = List.copyOf(annotations);
    }

    /** A conversation of format 1: no annotations. */
    public PoolConversation(String id, String situation, String language, GroupKind group, List<PoolSide> sides,
            List<String> topics, Set<Fact> requires, String mix, List<PoolMessage> messages) {
        this(id, situation, language, group, sides, topics, requires, mix, messages, 1, List.of());
    }

    public boolean isGroup() {
        return group != null;
    }
}
