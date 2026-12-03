// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.List;
import org.oblivios.decoy.content.style.StyleVector;
import org.oblivios.decoy.content.world.WorldPerson;

/**
 * Stands where the local model will stand, for the first emulator image only (ADR-409): every text stays as the pool
 * has it and every conversation is accepted. A text of such a decoy can be looked up in the pool. Whether any other
 * build may use it is not decided (ADR-410).
 */
public final class Unchanged implements Rewriter, Judge {
    @Override
    public FilledConversation rewrite(FilledConversation c, StyleVector owner, List<StyleVector> others, String language) {
        return c.with(c.messages(), true);
    }

    @Override
    public Verdict judge(FilledConversation c, WorldPerson self, List<WorldPerson> others) {
        return new Verdict(true, "");
    }
}
