// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.StringReader;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ThreadMatchTest {
    private static final List<PoolConversation> POOL = pool(
            conversation("a-friend", "FRIEND", "Ga je mee zwemmen", "Ja leuk", "Neem een handdoek mee", "Tot straks dan", "Ik ben er al"),
            conversation("b-parent", "PARENT", "Heb je al gegeten", "Ok", "Dag {NAME_B}, eet je mee", "[photo] kijk dit", "Bel me even terug"),
            conversation("c-friend", "OLD_FRIEND", "Lang niet gezien", "Ok", "Hoe is het nou", "Koffie binnenkort", "Ik mis die avonden"));

    private static final PoolConversation FRIEND = POOL.get(0);
    private static final PoolConversation PARENT = POOL.get(1);

    private static String conversation(String id, String relation, String... texts) {
        StringBuilder sb = new StringBuilder("#conv id=" + id + " sit=daily lang=nl group=- rel=-/" + relation
                + " age=30-40/55-65 gender=FEMALE/FEMALE reg=CASUAL/CASUAL topics=daily requires=- mix=-\n");
        for (int i = 0; i < 15; i++) { // the reader takes 15 to 40 messages: the rest is filler no test uses
            String text = i < texts.length ? texts[i] : "vulzin " + id.charAt(0) + " " + (char) ('a' + i);
            sb.append("0 12:").append(10 + i).append(i % 2 == 0 ? " A " : " B ").append(text).append('\n');
        }
        return sb.toString();
    }

    private static List<PoolConversation> pool(String... blocks) {
        PoolRead read = PoolReader.read(new StringReader(String.join("\n", blocks)));
        assertEquals(List.of(), read.errors());
        return read.conversations();
    }

    private static Optional<List<PoolSide>> sides(String... bodies) {
        return new ThreadMatch(POOL).find(List.of(bodies)).map(PoolConversation::sides);
    }

    @Test
    void twoTextsOfOneConversationGiveItsSides() {
        assertEquals(Optional.of(PARENT.sides()), sides("Heb je al gegeten", "Bel me even terug"));
    }

    @Test
    void oneTextIsNotEnough() {
        assertEquals(Optional.empty(), sides("Heb je al gegeten"));
        assertEquals(Optional.empty(), sides("Heb je al gegeten", "Heb je al gegeten", "iets anders"));
    }

    @Test
    void aTextInTwoConversationsDoesNotVote() {
        assertEquals(Optional.empty(), sides("Ok", "Heb je al gegeten"));
    }

    @Test
    void aSlotStandsForAnyWords() {
        assertEquals(Optional.of(PARENT.sides()), sides("Dag Sanne, eet je mee", "Bel me even terug"));
    }

    @Test
    void aPictureMarkerIsNotInTheStoredText() {
        assertEquals(Optional.of(PARENT.sides()), sides("kijk dit", "Bel me even terug"));
    }

    @Test
    void theMostVotesWin() {
        assertEquals(Optional.of(FRIEND.sides()), sides("Heb je al gegeten", "Bel me even terug",
                "Ga je mee zwemmen", "Ja leuk", "Tot straks dan"));
    }
}
