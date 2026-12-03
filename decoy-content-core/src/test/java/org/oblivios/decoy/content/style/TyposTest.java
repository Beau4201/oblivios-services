// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.style.StyleVector.Caps;
import org.oblivios.decoy.content.style.StyleVector.Length;
import org.oblivios.decoy.content.style.StyleVector.Punctuation;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.SmsMessage;

class TyposTest {
    private static final LanguagePack NL = LanguagePack.of("nl");
    private static final Instant T0 = Instant.parse("2026-03-02T09:00:00Z");
    private static final String PLAIN = "dit is een gewoon bericht over het weekend en de boodschappen";

    private static StyleVector style(double typoRate) {
        return new StyleVector(Register.NEUTRAL, Caps.STANDARD, Punctuation.FULL, 0, 1, Length.MEDIUM, typoRate, 0);
    }

    private static StyleBook book(double persona, double contact) {
        return new StyleBook(style(persona), Map.of("c1", style(persona)), Map.of("c1", style(contact)));
    }

    /** {@code n} messages that alternate between the persona and the contact {@code c1}, each with the text given. */
    private static FilledConversation conversation(int n, String text) {
        List<SmsMessage> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            boolean incoming = i % 2 == 1;
            out.add(new SmsMessage(T0.plusSeconds(60L * i), T0.plusSeconds(60L * i), incoming, text, true, null,
                    incoming ? SmsMessage.MessageStatus.RECEIVED : SmsMessage.MessageStatus.SENT, null, Origin.world("c1")));
        }
        return new FilledConversation("p1", "s", null, List.of("c1"), Set.of(), out, true);
    }

    private static List<String> bodies(FilledConversation c) {
        return c.messages().stream().map(SmsMessage::body).toList();
    }

    @Test
    void slipsDifferPerDecoy() {
        FilledConversation c = conversation(60, PLAIN);
        FilledConversation a = Typos.apply(c, book(0.5, 0.5), NL, Set.of(), new Random(1));
        FilledConversation b = Typos.apply(c, book(0.5, 0.5), NL, Set.of(), new Random(2));
        assertNotEquals(bodies(a), bodies(b), "two decoys got the same slips");
        assertNotEquals(bodies(c), bodies(a), "no slip was made");
        assertEquals(bodies(a), bodies(Typos.apply(c, book(0.5, 0.5), NL, Set.of(), new Random(1))), "one seed gave two results");
    }

    @Test
    void slotsMediaLaughsNumbersAndEmojiStay() {
        String text = "kom je om 12:30 naar Sanne 😂 hahaha [photo] 25 euro";
        FilledConversation c = conversation(4, text);
        boolean changed = false;
        for (long seed = 0; seed < 300; seed++) {
            for (String body : bodies(Typos.apply(c, book(1, 1), NL, Set.of("Sanne"), new Random(seed)))) {
                if (body.startsWith("*")) {
                    continue;
                }
                for (String kept : List.of("12:30", "Sanne", "😂", "hahaha", "[photo]", "25")) {
                    assertTrue(body.contains(kept), "'" + kept + "' was changed in: " + body);
                }
                changed |= !body.equals(text);
            }
        }
        assertTrue(changed, "no slip was made, so nothing was checked");
    }

    @Test
    void rateFollowsTheWriter() {
        FilledConversation c = conversation(40, PLAIN);
        for (long seed = 0; seed < 30; seed++) {
            FilledConversation r = Typos.apply(c, book(1, 0), NL, Set.of(), new Random(seed));
            assertTrue(r.messages().stream().filter(SmsMessage::incoming).allMatch(m -> m.body().equals(PLAIN)),
                    "a writer without slips made one");
            assertTrue(r.messages().stream().filter(m -> !m.incoming()).anyMatch(m -> !m.body().equals(PLAIN) && !m.body().startsWith("*")),
                    "the writer with a rate of 1 made no slip");
        }
        FilledConversation none = Typos.apply(c, book(0, 0), NL, Set.of(), new Random(3));
        assertEquals(bodies(c), bodies(none), "a rate of 0 changed the text");
    }

    /** The correction comes before the message that follows and before now, or not at all. */
    @Test
    void aCorrectionNeverPassesTheNextMessageOrNow() {
        List<SmsMessage> close = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            Instant at = T0.plusSeconds(8L * i);
            close.add(new SmsMessage(at, at, false, PLAIN, true, null, SmsMessage.MessageStatus.SENT, null, Origin.world("c1")));
        }
        FilledConversation c = new FilledConversation("p1", "s", null, List.of("c1"), Set.of(), close, true);
        Instant now = close.get(close.size() - 1).at().plusSeconds(2);
        int found = 0;
        for (long seed = 0; seed < 10; seed++) {
            List<SmsMessage> m = Typos.apply(c, book(1, 1), NL, Set.of(), now, new Random(seed)).messages();
            for (int i = 0; i < m.size(); i++) {
                found += m.get(i).body().startsWith("*") ? 1 : 0;
                assertTrue(!m.get(i).at().isAfter(now), "after now: " + m.get(i).at());
                if (i > 0) {
                    assertTrue(!m.get(i).at().isBefore(m.get(i - 1).at().plusSeconds(2)),
                            "under two seconds from the message before: " + m.get(i - 1).at() + " and " + m.get(i).at());
                }
            }
        }
        assertTrue(found > 0, "no correction was made, so nothing was checked");
    }

    @Test
    void aCorrectionFollowsItsMessageFromTheSameWriter() {
        FilledConversation c = conversation(200, PLAIN);
        int found = 0;
        for (long seed = 0; seed < 10; seed++) {
            List<SmsMessage> m = Typos.apply(c, book(1, 1), NL, Set.of(), new Random(seed)).messages();
            for (int i = 1; i < m.size(); i++) {
                if (m.get(i).body().startsWith("*")) {
                    found++;
                    assertEquals(m.get(i - 1).incoming(), m.get(i).incoming(), "a correction by the other writer");
                    assertFalse(m.get(i).at().isBefore(m.get(i - 1).at()), "a correction before its message");
                    assertTrue(PLAIN.contains(m.get(i).body().substring(1)), "a correction that is no word of the text");
                }
            }
        }
        assertTrue(found > 0, "no correction was made, so nothing was checked");
    }
}
