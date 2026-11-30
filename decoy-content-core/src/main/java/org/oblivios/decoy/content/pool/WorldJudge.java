// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.List;
import org.oblivios.decoy.content.world.WorldPerson;

/**
 * Judges whether a rewritten conversation fits the persona and its contacts, the people of the world: what {@link Judge}
 * does for the picker, which holds the old persona and contact model. The local model implements it on the device.
 * shortcut: a second interface for one purpose, until {@code ConversationPicker} is deleted; then {@link Judge} takes
 * this signature and this interface goes.
 */
public interface WorldJudge {
    Judge.Verdict judge(FilledConversation c, WorldPerson self, List<WorldPerson> others);
}
