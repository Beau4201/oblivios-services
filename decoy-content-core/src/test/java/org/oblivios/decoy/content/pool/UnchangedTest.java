// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.check.RuleFixtures;

/** The stand-in for the local model keeps every text and accepts every conversation. */
class UnchangedTest {
    private final FilledConversation conversation = RuleFixtures.conversation("c1", Set.of(), false, "x");

    @Test
    void rewriteKeepsEveryMessage() {
        FilledConversation out = new Unchanged().rewrite(conversation, null, List.of(), "nl");
        assertEquals(conversation.messages(), out.messages());
        assertTrue(out.rewritten());
    }

    @Test
    void judgeAcceptsEveryConversation() {
        assertTrue(new Unchanged().judge(conversation, null, List.of()).ok());
    }
}
