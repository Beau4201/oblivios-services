// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.List;
import org.oblivios.decoy.content.chronicle.Event;

/**
 * The conversations placed in the chronicle for one plan: the personal and group threads, the events the conversations
 * bring into the chronicle (layer {@code CONVERSATION}), one line per contact that got fewer conversations than its
 * relation is owed, each starting with the contact id and a space, and the {@link Supply} that says what the pool gave
 * and where it ran short.
 */
public record Placed(List<FilledConversation> conversations, List<Event> events, List<String> unfilled, Supply supply) {
    public Placed {
        conversations = List.copyOf(conversations);
        events = List.copyOf(events);
        unfilled = List.copyOf(unfilled);
    }
}
