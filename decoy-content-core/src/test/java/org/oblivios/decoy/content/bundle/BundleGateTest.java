// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;

class BundleGateTest {
    private static final LanguagePack NL = LanguagePack.of("nl");
    /** Stands in for the entity scan of the gate module: it knows one made-up name. */
    private static final Function<String, List<String>> SCAN =
            text -> text.contains("Zzyx") ? List.of("the name Zzyx") : List.of();

    private static List<String> findings(BundleKind kind, String text, Fact... presumes) {
        return findings(new Bundle("a", "nl", org.oblivios.decoy.content.persona.PersonaProfile.Gender.FEMALE, 20, 40, Set.of(), List.of(new BundleLine(kind, text, Set.of(presumes)))));
    }

    private static List<String> findings(Bundle b) {
        return BundleGate.findings(b, NL, SCAN);
    }

    private static void one(String part, List<String> found) {
        assertEquals(1, found.size(), found.toString());
        assertTrue(found.get(0).contains(part), found.toString());
    }

    @Test
    void aPlainLinePasses() {
        assertEquals(List.of(), findings(BundleKind.CALENDAR_MEETUP, "zz {PERSON} {PLACE} {TIME}"));
        assertEquals(List.of(), findings(BundleKind.NOTE_SHOPPING, "2x zz\n500 gram yy"));
    }

    @Test
    void nameOutsideASlotFails() {
        one("Zzyx", findings(BundleKind.CALENDAR_MEETUP, "zz met Zzyx"));
        one("a link", findings(BundleKind.SEARCH_TRIP, "www.zz.nl"));
    }

    @Test
    void dateInALineFails() {
        for (String text : List.of("zz 20:15", "zz 9.30 yy", "zz 3-5", "zz 12/08", "zz 3 mei", "zz mei 3", "zz 2027",
                "zz " + NL.list("weekdays").get(1))) {
            assertTrue(!findings(BundleKind.NOTE_TODO, text).isEmpty(), text);
        }
        assertEquals(List.of(), findings(BundleKind.NOTE_TODO, "zz in mei"));
    }

    @Test
    void slotTheKindDoesNotAllowFails() {
        one("{AMOUNT}", findings(BundleKind.CALENDAR_BIRTHDAY, "zz {AMOUNT}"));
        one("{NOPE}", findings(BundleKind.CALENDAR_BIRTHDAY, "zz {NOPE}"));
        one("brace", findings(BundleKind.CALENDAR_BIRTHDAY, "zz {PERSON"));
    }

    @Test
    void aChildSlotNeedsTheChildrenFact() {
        one("CHILDREN", findings(BundleKind.NOTE_TODO, "zz {CHILD}"));
        assertEquals(List.of(), findings(BundleKind.NOTE_TODO, "zz {CHILD}", Fact.CHILDREN));
        assertEquals(List.of(), findings(BundleKind.CALENDAR_FETCH_CHILD, "zz {CHILD}"));
    }

    @Test
    void aTagInTheTextFails() {
        // a writer once set a tag after the text (2026-11-28): the reader takes it as words the phone would show
        one("a tag inside the text", findings(BundleKind.NOTE_PACKING, "zz\nyy [presumes=WORKS]"));
    }

    @Test
    void unknownFactTagFails() {
        BundleRead r = BundleReader.read(new StringReader(
                "#format 1\n#bundle id=a lang=nl gender=FEMALE age=20-40 requires=-\nNOTE_TODO [presumes=YACHT] zz\n"));
        assertEquals(List.of(), r.bundles());
        one("YACHT", r.errors());
    }

    @Test
    void aWordOfAContactIsShortAndOnOneLine() {
        assertEquals(List.of(), findings(BundleKind.CONTACT_CONTEXT_SPORT, "x".repeat(BundleGate.MAX_CONTACT_CHARS)));
        one("contact", findings(BundleKind.CONTACT_CONTEXT_SPORT, "x".repeat(BundleGate.MAX_CONTACT_CHARS + 1)));
        one("contact", findings(BundleKind.CONTACT_GROUP_FAMILY, "zz\nyy"));
    }

    @Test
    void aSlotTwiceInALineFailsExceptInAMail() {
        one("{PERSON} twice", findings(BundleKind.CALENDAR_MEETUP, "zz {PERSON} yy {PERSON}"));
        one("{TIME} twice", findings(BundleKind.NOTE_TODO, "zz {TIME}\nyy {TIME}"));
        // a mail names its day in the subject and again in the body
        assertEquals(List.of(), findings(BundleKind.MAIL_APPOINTMENT, "zz {DAY}\nyy {DAY}"));
    }

    @Test
    void aSumInFiguresFails() {
        for (String text : List.of("zz 20 euro", "zz 20Euro yy", "zz € 20", "zz 20€", "zz $5")) {
            one("a sum", findings(BundleKind.NOTE_TODO, text));
        }
        assertEquals(List.of(), findings(BundleKind.NOTE_TODO, "zz 10 km\n500 gram\nzzeuro 3 yy"));
    }

    /** The names of the currencies are those of the language data, and the codes of ISO 4217. */
    @Test
    void aSumInAnyFormOfItsCurrencyFails() {
        for (String text : List.of("zz 20 EUR", "zz EUR 20", "zz GBP5 yy", "zz 20 usd", "zz 20 pond", "zz 20 dollar",
                "zz 20 Britse pond")) {
            one("a sum", findings(BundleKind.NOTE_TODO, text));
        }
        LanguagePack en = LanguagePack.of("en");
        for (String text : List.of("zz 20 euros", "zz 20 dollars", "zz 20 pounds", "zz 1 pound", "zz 20 US dollars")) {
            one("a sum", BundleGate.findings(new Bundle("a", "en", org.oblivios.decoy.content.persona.PersonaProfile.Gender.FEMALE, 20, 40,
                    Set.of(), List.of(new BundleLine(BundleKind.NOTE_TODO, text, Set.of()))), en, SCAN));
        }
        assertEquals(List.of(), findings(BundleKind.NOTE_TODO, "zz 20 europese yy\n3 ponden"));
    }

    @Test
    void aTitleOfOneLineHoldsNoBreak() {
        for (BundleKind kind : List.of(BundleKind.CALENDAR_GYM, BundleKind.ALARM_SCHOOL, BundleKind.SEARCH_GIFT)) {
            one("one line", findings(kind, "zz\nyy"));
        }
    }

    @Test
    void theTestBundlesPassTheGate() {
        for (Bundle b : TestBundles.all()) {
            assertEquals(List.of(), BundleGate.findings(b, LanguagePack.of(b.lang()), SCAN), b.id());
        }
    }

    @Test
    void aMailAboutAnAppointmentMayNameThePet() {
        assertEquals(List.of(), findings(BundleKind.MAIL_APPOINTMENT, "zz {PET}"));
    }

    @Test
    void findingsNameTheLine() {
        Bundle b = new Bundle("a", "nl", org.oblivios.decoy.content.persona.PersonaProfile.Gender.FEMALE, 20, 40, Set.of(), List.of(
                new BundleLine(BundleKind.NOTE_TODO, "zz", Set.of()),
                new BundleLine(BundleKind.NOTE_TODO, "zz Zzyx", Set.of())));
        one("line 2 (NOTE_TODO)", findings(b));
    }
}
