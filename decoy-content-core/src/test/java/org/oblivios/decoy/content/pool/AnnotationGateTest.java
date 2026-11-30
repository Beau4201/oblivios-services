// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.SmsMessage;

class AnnotationGateTest {
    private static final LanguagePack NL = LanguagePack.of("nl");

    /** A conversation of the given texts, A and B in turn from 10:00, one minute apart on day 0, with the notes. */
    private static PoolConversation conv(String[] texts, Annotation... notes) {
        List<PoolSide> sides = List.of(new PoolSide('A', null, new AgeBand(30, 39), Gender.FEMALE, Register.CASUAL),
                new PoolSide('B', Relation.FRIEND, new AgeBand(30, 39), Gender.MALE, Register.CASUAL));
        List<PoolMessage> messages = new ArrayList<>();
        for (int i = 0; i < texts.length; i++) {
            messages.add(new PoolMessage(0, 600 + i, i % 2 == 0 ? 'A' : 'B', texts[i]));
        }
        return new PoolConversation("t-1", "test-situation", "nl", null, sides, List.of(), Set.of(), "", messages, 2, List.of(notes));
    }

    private static PoolConversation one(String text, Annotation... notes) {
        return conv(new String[] {text}, notes);
    }

    private static void assertClean(PoolConversation c) {
        assertEquals(List.of(), AnnotationGate.findings(c, NL));
    }

    private static void assertFinds(String part, PoolConversation c) {
        List<String> findings = AnnotationGate.findings(c, NL);
        assertTrue(findings.stream().anyMatch(f -> f.contains(part)), "no finding with '" + part + "' in " + findings);
    }

    private static EventNote event(int message, int dayOffset, LocalTime at, Trace... leaves) {
        return new EventNote(message, "e1", EventKind.MEETUP, List.of("B"), '\0', null, dayOffset, at, null, Set.of(leaves));
    }

    @Test
    void unannotatedTimePhraseFails() {
        assertFinds("morgen", one("ik haal hem morgen op"));
        assertClean(one("ik haal hem morgen op", new TimeNote(1, "morgen", 1, null)));
        assertClean(one("niets bijzonders"));
    }

    @Test
    void aNumberPatternIsAPhraseToo() {
        assertFinds("over 2 uur", one("ik ben er over 2 uur"));
        assertClean(one("ik ben er over 2 uur", new TimeNote(1, "over 2 uur", 0, LocalTime.of(12, 0))));
        assertClean(one("ik ben er over twee uur"));
    }

    @Test
    void aPhraseIsMatchedAsWholeWords() {
        assertClean(one("goedemorgen allemaal"));
        assertFinds("overmorgen", one("tot overmorgen"));
        assertClean(one("tot overmorgen", new TimeNote(1, "overmorgen", 2, null)));
    }

    @Test
    void theNoteMustBeOfTheMessageAndNameThePhrase() {
        PoolConversation other = conv(new String[] {"ik haal hem morgen op", "ja"}, new TimeNote(2, "morgen", 1, null));
        assertFinds("morgen", other);
        assertFinds("morgen", one("ik haal hem morgen op", new TimeNote(1, "vandaag", 0, null)));
    }

    @Test
    void nameOtherNeedsARole() {
        assertFinds("NAME_OTHER", one("{NAME_OTHER} komt ook"));
        assertClean(one("{NAME_OTHER} komt ook", new RoleNote(1, Slot.NAME_OTHER, Role.COLLEAGUE)));
        assertFinds("NAME_OTHER", conv(new String[] {"{NAME_OTHER} komt ook", "ok"}, new RoleNote(2, Slot.NAME_OTHER, Role.COLLEAGUE)));
    }

    @Test
    void amountNeedsMoney() {
        assertFinds("AMOUNT", one("ik betaal {AMOUNT}"));
        assertClean(one("ik betaal {AMOUNT}", new MoneyNote(1, "12.50", 'A', "B")));
    }

    @Test
    void theDayAndTimeSlotsNeedTheirValue() {
        assertFinds("DAY", one("zie je {DAY}?"));
        assertClean(one("zie je {DAY}?", new TimeNote(1, "{DAY}", 1, null)));
        assertFinds("TIME", one("om {TIME} dan", new TimeNote(1, "{TIME}", 1, null)));
        assertClean(one("om {TIME} dan", new TimeNote(1, "{TIME}", 1, LocalTime.of(15, 0))));
    }

    @Test
    void photoMarkerNeedsMedia() {
        assertFinds("[photo]", one("kijk [photo]"));
        assertClean(one("kijk [photo]", new MediaNote(1, MediaNote.Kind.PHOTO, 'A', "e1")));
        assertClean(one("kijk [photo]", event(1, 0, null, Trace.PHOTO)));
        assertFinds("[photo]", one("kijk [photo]", event(1, 0, null, Trace.CALL)));
        assertFinds("[video]", one("kijk [video]", new MediaNote(1, MediaNote.Kind.PHOTO, 'A', "e1")));
        assertClean(one("kijk [video]", new MediaNote(1, MediaNote.Kind.VIDEO, 'A', "e1")));
        assertFinds("[voice", one("[voice 0:12]"));
        assertClean(one("[voice 0:12]", new MediaNote(1, MediaNote.Kind.AUDIO, 'A', "e1")));
    }

    @Test
    void stickerAndLinkNeedTheirMediaNote() {
        assertFinds("[sticker]", one("[sticker]"));
        assertFinds("[link]", one("kijk [link]"));
        assertClean(one("[sticker]", new MediaNote(1, MediaNote.Kind.STICKER, 'A', null)));
        assertClean(one("kijk [link]", new MediaNote(1, MediaNote.Kind.LINK, 'B', null)));
        assertFinds("[sticker]", one("[sticker]", new MediaNote(1, MediaNote.Kind.LINK, 'A', null)));
        assertFinds("[link]", one("kijk [link]", new MediaNote(1, MediaNote.Kind.PHOTO, 'A', "e1")));
    }

    @Test
    void eventBeforeItsAnnouncementFails() {
        TimeNote morgen = new TimeNote(1, "morgen", 1, null);
        assertClean(one("tot morgen", morgen, event(1, 1, LocalTime.of(9, 0))));
        assertFinds("before", one("tot morgen", morgen, event(1, -1, null)));
        assertFinds("before", one("tot morgen", morgen, event(1, 0, LocalTime.of(9, 0))));
        assertClean(one("tot morgen", morgen, event(1, 0, LocalTime.of(18, 0))));
    }

    @Test
    void anEventOfNowLiesWithinHalfAnHour() {
        assertClean(one("ik bel nu", event(1, 0, LocalTime.of(10, 20))));
        assertClean(one("ik bel nu", event(1, 0, null)));
        assertFinds("30 minutes", one("ik bel nu", event(1, 0, LocalTime.of(11, 0))));
        assertFinds("30 minutes", one("ik bel nu", event(1, 1, LocalTime.of(10, 0))));
    }

    @Test
    void phraseListsExistInEveryLanguage() {
        for (String tag : LanguagePack.available()) {
            LanguagePack pack = LanguagePack.of(tag);
            for (String key : List.of("gate.time.phrases", "gate.future.phrases", "gate.now.phrases")) {
                List<String> phrases = pack.list(key);
                assertFalse(phrases.isEmpty(), tag + " has no " + key);
                phrases.forEach(p -> assertFalse(p.isBlank(), tag + " " + key + " holds an empty entry"));
            }
            assertTrue(pack.list("gate.time.phrases").containsAll(pack.list("gate.future.phrases")),
                    tag + ": a future phrase is a time phrase too");
        }
    }

    private static FilledConversation filled(String... bodies) {
        List<SmsMessage> messages = new ArrayList<>();
        for (String body : bodies) {
            messages.add(new SmsMessage(Instant.parse("2026-03-02T10:00:00Z"), Instant.parse("2026-03-02T10:00:00Z"), false, body, true,
                    null, SmsMessage.MessageStatus.SENT, null, Origin.event("x")));
        }
        return new FilledConversation("t-1", "test-situation", null, List.of("c1"), Set.of(), messages, true);
    }

    @Test
    void rewriteThatDropsAFactIsRejected() {
        PoolConversation source = one("tot morgen {TIME}", new TimeNote(1, "morgen", 1, null));
        assertEquals(List.of(), AnnotationGate.sameFacts(source, filled("dan tot Morgen om 15:00"), NL));
        List<String> dropped = AnnotationGate.sameFacts(source, filled("dan tot straks om 15:00"), NL);
        assertEquals(1, dropped.size(), dropped.toString());
        assertTrue(dropped.get(0).contains("morgen"), dropped.get(0));
    }

    @Test
    void aRewriteKeepsTheAmountAndTheMedia() {
        PoolConversation money = one("ik betaal {AMOUNT}", new MoneyNote(1, "12.50", 'A', "B"));
        assertEquals(List.of(), AnnotationGate.sameFacts(money, filled("ik maak 12,50 over"), NL));
        assertEquals(List.of(), AnnotationGate.sameFacts(money, filled("ik maak 12.50 over"), NL));
        assertEquals(1, AnnotationGate.sameFacts(money, filled("ik maak 12 over"), NL).size());
        assertEquals(1, AnnotationGate.sameFacts(money, filled("ik maak 112,50 over"), NL).size());
        PoolConversation whole = one("ik betaal {AMOUNT}", new MoneyNote(1, "80", 'A', "B"));
        assertEquals(List.of(), AnnotationGate.sameFacts(whole, filled("80 euro"), NL));
        PoolConversation photo = one("kijk [photo]", new MediaNote(1, MediaNote.Kind.PHOTO, 'A', "e1"));
        assertEquals(List.of(), AnnotationGate.sameFacts(photo, filled("kijk eens [photo]"), NL));
        assertEquals(1, AnnotationGate.sameFacts(photo, filled("kijk eens"), NL).size());
    }

    @Test
    void aRewriteKeepsEveryMessage() {
        PoolConversation source = conv(new String[] {"een", "twee"});
        assertEquals(1, AnnotationGate.sameFacts(source, filled("een"), NL).size());
        assertEquals(List.of(), AnnotationGate.sameFacts(source, filled("1", "2"), NL));
    }
}
