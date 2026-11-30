// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.lang.LanguagePack;

/** The random test pool is a pool of format 2: what the planner's tests place has to pass the gate of the real pool. */
class TestPoolTest {
    private static final List<PoolConversation> POOL = TestPool.random(2000, Seed.of(5, 5));

    @Test
    void everyConversationIsOfFormat2() {
        assertTrue(POOL.stream().allMatch(c -> c.format() == 2));
    }

    @Test
    void everyConversationPassesTheSchemaAndTheGate() {
        for (PoolConversation c : POOL) {
            assertEquals(List.of(), PoolSchema.check(c), c.id());
            assertEquals(List.of(), AnnotationGate.findings(c, LanguagePack.of(c.language())), c.id());
        }
    }

    @Test
    void everySlotThatAsksForANoteHasOne() {
        long slots = POOL.stream().flatMap(c -> c.messages().stream()).filter(m -> m.text().contains("{AMOUNT}")).count();
        long notes = POOL.stream().flatMap(c -> c.annotations().stream()).filter(a -> a instanceof MoneyNote).count();
        assertTrue(slots > 0, "the pool holds no amount, so the test says nothing");
        assertEquals(slots, notes);
    }
}
