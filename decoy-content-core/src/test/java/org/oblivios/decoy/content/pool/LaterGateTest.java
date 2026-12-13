// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.surface.Relation;

class LaterGateTest {
    private static final Set<String> TIME_WORDS = Set.of("morgen", "vanavond");
    private static final List<PoolSide> TWO = List.of(side('A', null), side('B', Relation.FRIEND));

    private static PoolSide side(char letter, Relation relation) {
        return new PoolSide(letter, relation, new AgeBand(30, 40), Gender.FEMALE, Register.CASUAL);
    }

    private static List<PoolMessage> texts(String... texts) {
        List<PoolMessage> out = new ArrayList<>();
        for (int i = 0; i < texts.length; i++) {
            out.add(new PoolMessage(0, 720 + i, i % 2 == 0 ? 'A' : 'B', texts[i]));
        }
        return out;
    }

    private static PoolConversation exchange(List<PoolMessage> messages) {
        return new PoolConversation("later-nl-friend-a", "later", "nl", null, TWO, List.of("daily"), Set.of(), "any", messages);
    }

    private static List<String> problems(PoolConversation c) {
        return LaterGate.problems(c, TIME_WORDS);
    }

    private static void refused(PoolConversation c) {
        assertFalse(problems(c).isEmpty(), "passed: " + c.messages());
    }

    private static void refused(String second) {
        refused(exchange(texts("hoe gaat het", second)));
    }

    @Test
    void aPlainExchangePasses() {
        assertEquals(List.of(), problems(exchange(texts("hoe gaat het", "goed, met jou", "ook goed hoor"))));
        assertEquals(List.of(), problems(exchange(texts("hoe gaat het", "de morgenster staat mooi")))); // whole words only
    }

    @Test
    void twoToSixMessages() {
        refused(exchange(texts("een bericht")));
        refused(exchange(texts("a b", "c d", "e f", "g h", "i j", "k l", "m n")));
    }

    @Test
    void oneDayWithinThreeHours() {
        refused(exchange(List.of(new PoolMessage(0, 600, 'A', "hoi"), new PoolMessage(1, 600, 'B', "hallo"))));
        refused(exchange(List.of(new PoolMessage(1, 600, 'A', "hoi"), new PoolMessage(1, 601, 'B', "hallo"))));
        refused(exchange(List.of(new PoolMessage(0, 600, 'A', "hoi"), new PoolMessage(0, 781, 'B', "hallo"))));
        assertEquals(List.of(), problems(exchange(List.of(new PoolMessage(0, 600, 'A', "hoi"), new PoolMessage(0, 780, 'B', "hallo")))));
    }

    @Test
    void twoPeopleBothWriting() {
        refused(new PoolConversation("x", "later", "nl", GroupKind.values()[0], TWO, List.of("daily"), Set.of(), "any",
                texts("hoi", "hallo")));
        refused(exchange(List.of(new PoolMessage(0, 600, 'A', "hoi"), new PoolMessage(0, 601, 'A', "ben je er"))));
    }

    @Test
    void noRequiredFactAndNoAnnotation() {
        refused(new PoolConversation("x", "later", "nl", null, TWO, List.of("daily"), Set.of(Fact.values()[0]), "any",
                texts("hoi", "hallo")));
        refused(new PoolConversation("x", "later", "nl", null, TWO, List.of("daily"), Set.of(), "any", texts("hoi", "hallo"), 2,
                List.of(new TimeNote(1, "hoi", 0, null))));
    }

    @Test
    void noSlot() {
        refused("dag {NAME_A}");
    }

    @Test
    void noDigit() {
        refused("om 8 dan");
    }

    @Test
    void noBar() {
        refused("a|b");
    }

    @Test
    void noMediaMarker() {
        refused("[photo] kijk");
    }

    @Test
    void noLinkOrAddress() {
        refused("kijk op voorbeeld.nl");
    }

    @Test
    void noWordOfTime() {
        refused("tot Morgen!");
        refused("vanavond");
    }

    @Test
    void aLaterFileIsReadWithTheGate() {
        String head = "#conv id=later-nl-friend-a sit=later lang=nl group=- rel=-/FRIEND age=18-80/18-80 gender=FEMALE/FEMALE"
                + " reg=CASUAL/CASUAL topics=daily requires=- mix=any\n";
        PoolRead good = PoolReader.readLater(new StringReader(head + "0 12:00 A hoe is het\n0 12:01 B goed hoor\n"), TIME_WORDS);
        assertEquals(List.of(), good.errors());
        assertEquals(1, good.conversations().size());
        PoolRead bad = PoolReader.readLater(new StringReader(head + "0 12:00 A tot morgen\n0 12:01 B goed hoor\n"), TIME_WORDS);
        assertEquals(1, bad.errors().size());
        assertEquals(List.of(), bad.conversations());
    }
}
