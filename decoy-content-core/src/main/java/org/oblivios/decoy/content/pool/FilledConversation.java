// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.surface.SmsMessage;

/**
 * A pool conversation placed in the plan: its slots filled, its messages dated. {@code contactIds} holds the one
 * contact of a one-to-one conversation, or the members of a group in side order. {@code rewritten} is true once the
 * {@link Rewriter} has rewritten it; a plan for a device holds no other (validator rule {@code R-UNREWRITTEN}).
 *
 * <p>What the {@link ConversationPlacer} adds: {@code startDay} is the day of the first pool day, {@code eventIds} are
 * the chronicle events the conversation brought (ids as in {@code Placed.events}), {@code origin} is where the thread
 * comes from, and {@code cast} names, per role the talk mentions, the person of the world who holds it (the examiner
 * rule {@code F-ROLE} checks it). A conversation that no placer made has no start day, no events and no cast.
 */
public record FilledConversation(String poolId, String situation, GroupKind group, List<String> contactIds, Set<Fact> requires,
        List<SmsMessage> messages, boolean rewritten, LocalDate startDay, List<String> eventIds, Origin origin, Map<Role, String> cast) {
    public FilledConversation {
        contactIds = List.copyOf(contactIds);
        requires = Set.copyOf(requires);
        messages = List.copyOf(messages);
        eventIds = List.copyOf(eventIds);
        cast = Map.copyOf(cast);
        if (origin == null) {
            origin = Origin.world(contactIds.get(0));
        }
    }

    /** A conversation that no placer made (a fixture, the picker): no start day, no events, no cast. */
    public FilledConversation(String poolId, String situation, GroupKind group, List<String> contactIds, Set<Fact> requires,
            List<SmsMessage> messages, boolean rewritten) {
        this(poolId, situation, group, contactIds, requires, messages, rewritten, null, List.of(), null, Map.of());
    }

    /** The same conversation with other messages and the rewrite flag, everything else kept. */
    public FilledConversation with(List<SmsMessage> newMessages, boolean nowRewritten) {
        return new FilledConversation(poolId, situation, group, contactIds, requires, newMessages, nowRewritten, startDay, eventIds, origin,
                cast);
    }
}
