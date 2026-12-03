// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.Month;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.chronicle.DayKind;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.surface.Relation;

class PoolReaderTest {

    private static final String ONE_TO_ONE = "#conv id=%s sit=plan-a-drink lang=en group=- rel=-/FRIEND age=25-34/25-34 "
            + "gender=FEMALE/MALE reg=CASUAL/STREET topics=drinks,weekend requires=CAR,DOG mix=-";

    /** A one-to-one conversation of {@code n} messages, A and B in turn, one minute apart on day 0. */
    private static String oneToOne(String id, int n) {
        StringBuilder sb = new StringBuilder(String.format(ONE_TO_ONE, id)).append('\n');
        for (int i = 0; i < n; i++) {
            sb.append(String.format("0 %02d:%02d %s %s%n", 10 + i / 60, i % 60, i % 2 == 0 ? "A" : "B",
                    i == 0 ? "drinks at {PLACE_CAFE} on {DAY}?" : "message " + i));
        }
        return sb.toString();
    }

    /** A group conversation of {@code sides} sides and {@code n} messages, written in turn by every side. */
    private static String group(String id, int sides, int n, String kind) {
        StringBuilder rel = new StringBuilder("-");
        StringBuilder age = new StringBuilder("30-39");
        StringBuilder gender = new StringBuilder("FEMALE");
        StringBuilder reg = new StringBuilder("CASUAL");
        for (int i = 1; i < sides; i++) {
            rel.append("/FRIEND");
            age.append("/30-39");
            gender.append(i % 2 == 0 ? "/FEMALE" : "/MALE");
            reg.append("/CASUAL");
        }
        StringBuilder sb = new StringBuilder("#conv id=" + id + " sit=friends-weekend lang=nl group=" + kind + " rel=" + rel + " age=" + age
                + " gender=" + gender + " reg=" + reg + " topics=weekend requires=- mix=-\n");
        for (int i = 0; i < n; i++) {
            sb.append(String.format("%d %02d:%02d %c bericht %d%n", i / 20, 9 + (i % 20) / 4, (i % 4) * 10, (char) ('A' + i % sides), i));
        }
        return sb.toString();
    }

    private static PoolRead read(String text) {
        return PoolReader.read(new StringReader(text));
    }

    private static void assertRejected(String text, String reason) {
        PoolRead r = read(text);
        assertTrue(r.conversations().isEmpty(), "accepted: " + reason);
        assertFalse(r.errors().isEmpty(), "no error for: " + reason);
    }

    @Test
    void readsAWellFormedConversation() {
        PoolRead r = read(oneToOne("en-1-1", 15));
        assertEquals(List.of(), r.errors());
        PoolConversation c = r.conversations().get(0);
        assertEquals("en-1-1", c.id());
        assertEquals("plan-a-drink", c.situation());
        assertEquals("en", c.language());
        assertNull(c.group());
        assertFalse(c.isGroup());
        assertEquals(2, c.sides().size());
        PoolSide a = c.sides().get(0);
        PoolSide b = c.sides().get(1);
        assertEquals('A', a.letter());
        assertNull(a.relation());
        assertEquals(new AgeBand(25, 34), a.age());
        assertEquals(Gender.FEMALE, a.gender());
        assertEquals(Register.CASUAL, a.register());
        assertEquals('B', b.letter());
        assertEquals(Relation.FRIEND, b.relation());
        assertEquals(Gender.MALE, b.gender());
        assertEquals(Register.STREET, b.register());
        assertEquals(List.of("drinks", "weekend"), c.topics());
        assertEquals(Set.of(Fact.CAR, Fact.DOG), c.requires());
        assertEquals("", c.mix());
        assertEquals(15, c.messages().size());
        assertEquals(new PoolMessage(0, 600, 'A', "drinks at {PLACE_CAFE} on {DAY}?"), c.messages().get(0));
        assertEquals(new PoolMessage(0, 601, 'B', "message 1"), c.messages().get(1));
    }

    @Test
    void malformedConversationIsSkippedWithItsLine() {
        String bad = oneToOne("en-1-2", 15).replace("message 3", "see {FOO} there");
        PoolRead r = read(oneToOne("en-1-1", 15) + bad + oneToOne("en-1-3", 15));
        assertEquals(List.of("en-1-1", "en-1-3"), r.conversations().stream().map(PoolConversation::id).toList());
        assertEquals(1, r.errors().size(), r.errors().toString());
        String e = r.errors().get(0);
        assertTrue(e.startsWith("line "), e);
        assertTrue(e.contains("{FOO}"), e);
        assertTrue(e.startsWith("line 21:"), "the message line of the second block: " + e);
    }

    @Test
    void bomAndCrlfAreAccepted() {
        PoolRead r = read("\uFEFF" + oneToOne("en-1-1", 15).replace("\n", "\r\n"));
        assertEquals(List.of(), r.errors());
        assertEquals(1, r.conversations().size());
        assertFalse(r.conversations().get(0).messages().get(1).text().endsWith("\r"));
    }

    @Test
    void messageCountOutsideFifteenToFortyIsRejected() {
        assertRejected(oneToOne("en-1-1", 14), "14 messages");
        assertRejected(oneToOne("en-1-1", 41), "41 messages");
        assertEquals(1, read(oneToOne("en-1-1", 40)).conversations().size());
    }

    @Test
    void phoneLikeDigitsUrlsAndAddressesAreRejected() {
        assertRejected(oneToOne("x", 15).replace("message 3", "call 0612345678"), "phone number");
        assertRejected(oneToOne("x", 15).replace("message 3", "see http://example.org"), "url");
        assertRejected(oneToOne("x", 15).replace("message 3", "see www.example.org"), "www");
        assertRejected(oneToOne("x", 15).replace("message 3", "mail me at sam@example"), "address");
        assertEquals(1, read(oneToOne("x", 15).replace("message 3", "at 12345 and @ 5")).conversations().size());
    }

    @Test
    void timesMustNotGoBack() {
        assertRejected(oneToOne("x", 15).replace("0 10:05 B message 5", "0 09:05 B message 5"), "time back");
        assertRejected(oneToOne("x", 15).replace("0 10:05 B message 5", "3 10:05 B message 5"), "day 3 in a one-to-one");
    }

    @Test
    void unknownLanguageIsRejected() {
        assertRejected(oneToOne("x", 15).replace("lang=en", "lang=de"), "de");
    }

    @Test
    void bothSidesOfAOneToOneWrite() {
        assertRejected(oneToOne("x", 15).replaceAll("(?m)^(0 \\d\\d:\\d\\d) B ", "$1 A "), "only A writes");
    }

    @Test
    void tabsAndEmptyOrLongTextsAreRejected() {
        assertRejected(oneToOne("x", 15).replace("message 3", "a\tb"), "tab");
        assertRejected(oneToOne("x", 15).replace("message 3", "x".repeat(501)), "501 characters");
        assertRejected(oneToOne("x", 15).replace(" B message 3", " B"), "no text");
    }

    @Test
    void readsAGroupConversation() {
        PoolRead r = read(group("nl-1-1", 5, 30, "FRIENDS"));
        assertEquals(List.of(), r.errors());
        PoolConversation c = r.conversations().get(0);
        assertTrue(c.isGroup());
        assertEquals(GroupKind.FRIENDS, c.group());
        assertEquals(5, c.sides().size());
        for (int i = 0; i < 5; i++) {
            PoolSide s = c.sides().get(i);
            assertEquals((char) ('A' + i), s.letter());
            assertEquals(i == 0 ? null : Relation.FRIEND, s.relation());
            assertEquals(new AgeBand(30, 39), s.age());
            assertEquals(i == 0 || i % 2 == 0 ? Gender.FEMALE : Gender.MALE, s.gender());
        }
        assertEquals(Set.of(), c.requires());
    }

    @Test
    void groupWithMoreThanEightSidesIsRejected() {
        assertRejected(group("x", 9, 30, "FRIENDS"), "nine sides");
        assertEquals(1, read(group("x", 8, 30, "FRIENDS")).conversations().size());
    }

    @Test
    void oneToOneOverFortyIsRejectedAndGroupUpToSixtyIsAccepted() {
        assertRejected(oneToOne("x", 41), "41 one-to-one");
        assertEquals(1, read(group("x", 4, 60, "FAMILY")).conversations().size());
        assertRejected(group("x", 4, 61, "FAMILY"), "61 in a group");
    }

    @Test
    void groupNeedsTheOwnerAndTwoOthersWriting() {
        String onlyTwo = group("x", 4, 30, "FRIENDS").replaceAll("(?m)^(\\d \\d\\d:\\d\\d) [CD] ", "$1 B ");
        assertRejected(onlyTwo, "only A and B write");
    }

    @Test
    void groupKindOnlyWithMoreThanTwoSides() {
        assertRejected(oneToOne("x", 15).replace("group=-", "group=FRIENDS"), "a group kind on two sides");
        assertRejected(group("x", 4, 30, "FRIENDS").replace("group=FRIENDS", "group=-"), "three or more sides without a kind");
        assertRejected(group("x", 4, 30, "FRIENDS").replace("group=FRIENDS", "group=PARTY"), "unknown kind");
    }

    @Test
    void listLengthsMustMatchTheSides() {
        assertRejected(oneToOne("x", 15).replace("age=25-34/25-34", "age=25-34"), "one age for two sides");
        assertRejected(oneToOne("x", 15).replace("reg=CASUAL/STREET", "reg=CASUAL/STREET/CASUAL"), "three registers");
        assertRejected(oneToOne("x", 15).replace("rel=-/FRIEND", "rel=FRIEND/FRIEND"), "a relation for the persona");
        assertRejected(oneToOne("x", 15).replace("0 10:05 B", "0 10:05 C"), "a message of a side that does not exist");
    }

    /** {@code Math.abs(Integer.MIN_VALUE)} is negative, so a bound written as abs(d) > 366 lets exactly that value through (DECOY-R5). */
    @Test
    void aDayOffsetAtTheEdgeOfTheIntRangeIsRefused() {
        assertRejected(annotated("x", FIRST, "@1 time \"morgen\" day=-2147483648"), "the smallest int as a day offset");
        assertRejected(annotated("x", FIRST, "@1 time \"morgen\" day=+367"), "one day beyond the bound");
        assertRejected(annotated("x", FIRST, "@1 time \"morgen\" day=-367"), "one day before the bound");
    }

    @Test
    void anAgeBandHasOneOrTwoNumbers() {
        assertRejected(oneToOne("x", 15).replace("age=25-34/25-34", "age=20-30-40/25-34"), "three numbers in a band");
        assertRejected(oneToOne("x", 15).replace("age=25-34/25-34", "age=25-34-/25-34"), "a trailing dash");
        assertRejected(oneToOne("x", 15).replace("age=25-34/25-34", "age=-34/25-34"), "an empty first number");
    }

    /** The lines of the pool file are the same on every device (DECOY-R1). */
    @Test
    void annotationLinesAreAsciiWhateverTheDefaultLocale() {
        java.util.Locale before = java.util.Locale.getDefault(java.util.Locale.Category.FORMAT);
        java.util.Locale.setDefault(java.util.Locale.Category.FORMAT, java.util.Locale.forLanguageTag("ar-EG-u-nu-arab"));
        try {
            List<Annotation> read = read(annotated("nl-1-1", FIRST, PICKUP)).conversations().get(0).annotations();
            assertFalse(read.isEmpty());
            for (Annotation a : read) {
                String line = AnnotationLines.of(a);
                assertTrue(line.chars().allMatch(c -> c < 128), line);
            }
        } finally {
            java.util.Locale.setDefault(java.util.Locale.Category.FORMAT, before);
        }
    }

    @Test
    void brokenHeaderIsRejected() {
        assertRejected(oneToOne("x", 15).replace(" mix=-", ""), "missing key");
        assertRejected(oneToOne("x", 15).replace(" mix=-", " mix=- colour=red"), "unknown key");
        assertRejected(oneToOne("x", 15).replace("sit=plan-a-drink", "sit=Plan_A"), "situation id");
        assertRejected(oneToOne("x", 15).replace("requires=CAR,DOG", "requires=CAR,UNICORN"), "unknown fact");
    }

    // ---- format 2 ----

    private static final String FIRST = "morgen om kwart over drie haal ik hem op";

    /** The school pick-up of the design. */
    private static final String[] PICKUP = {
        "@1 time \"morgen\" day=+1",
        "@1 time \"kwart over drie\" day=+1 at=15:15",
        "@1 event e1 FETCH_CHILD who=OWN_CHILD by=B where=SCHOOL day=+1 at=15:15 until=18:30",
        "@1 days kind=SCHOOL_DAY",
        "@3 presence B where=SCHOOL day=+1 until=14:00",
        "@8 event e2 ACTIVITY who=OWN_CHILD day=+1 at=16:30"
    };

    /** One one-to-one conversation (language tag nl) of 15 messages, the first with the text {@code first}, then the annotation lines. */
    private static String conv(String id, String first, String... notes) {
        StringBuilder sb = new StringBuilder("#conv id=" + id + " sit=school-pickup lang=nl group=- rel=-/FRIEND age=30-39/30-39 "
                + "gender=FEMALE/MALE reg=CASUAL/CASUAL topics=school requires=- mix=-\n");
        for (int i = 0; i < 15; i++) {
            sb.append(String.format("0 10:%02d %s %s%n", i, i % 2 == 0 ? "A" : "B", i == 0 ? first : "bericht " + i));
        }
        for (String n : notes) {
            sb.append(n).append('\n');
        }
        return sb.toString();
    }

    private static String annotated(String id, String first, String... notes) {
        return "#format 2\n" + conv(id, first, notes);
    }

    @Test
    void readsAnnotatedConversation() {
        PoolRead r = read(annotated("nl-1-1", FIRST, PICKUP));
        assertEquals(List.of(), r.errors());
        PoolConversation c = r.conversations().get(0);
        assertEquals(2, c.format());
        assertEquals(6, c.annotations().size());
        assertEquals(new TimeNote(1, "morgen", 1, null), c.annotations().get(0));
        assertEquals(new TimeNote(1, "kwart over drie", 1, LocalTime.of(15, 15)), c.annotations().get(1));
        assertEquals(new EventNote(1, "e1", EventKind.FETCH_CHILD, List.of("OWN_CHILD"), 'B', "SCHOOL", 1, LocalTime.of(15, 15),
                LocalTime.of(18, 30), Set.of()), c.annotations().get(2));
        assertEquals(new DayNote(1, Set.of(DayKind.SCHOOL_DAY), Set.of(), Set.of()), c.annotations().get(3));
        assertEquals(new PresenceNote(3, 'B', "SCHOOL", 1, null, LocalTime.of(14, 0)), c.annotations().get(4));
        assertEquals(new EventNote(8, "e2", EventKind.ACTIVITY, List.of("OWN_CHILD"), '\0', null, 1, LocalTime.of(16, 30), null,
                Set.of()), c.annotations().get(5));
        assertEquals(15, c.messages().size());
    }

    private static final String[] EVERY_KIND = {
        "@1 event e1 MEETUP who=B,OWN_CHILD day=0 leaves=CALL,PAYMENT,APPOINTMENT,PARCEL,PHOTO",
        "@2 days kind=WORKDAY,HOLIDAY weekdays=MON,FRI months=1,12",
        "@2 role NAME_OTHER=COLLEAGUE",
        "@2 change NEW_JOB who=A",
        "@4 money slot=AMOUNT value=12.50 from=A to=B",
        "@4 money slot=AMOUNT value=80 from=A to=BANK",
        "@5 media PHOTO by=B event=e1",
        "@6 presence A where=HOME day=-1 from=08:00",
        "@1 time \"morgen\" day=+1 at=09:30",
        "@5 media STICKER by=B",
        "@6 media LINK by=A event=e1"
    };

    @Test
    void annotationsWriteBackAsTheyWereRead() {
        for (String[] notes : List.of(EVERY_KIND, PICKUP)) {
            List<Annotation> read = read(annotated("nl-1-1", FIRST, notes)).conversations().get(0).annotations();
            assertEquals(notes.length, read.size());
            String[] lines = read.stream().map(AnnotationLines::of).toArray(String[]::new);
            assertEquals(read, read(annotated("nl-1-1", FIRST, lines)).conversations().get(0).annotations());
        }
    }

    @Test
    void readsAndWritesEveryNeed() {
        String[] needs = {"@1 event e1 MEETUP day=+1 at=19:00", "@1 needs fact=SELF_EMPLOYED", "@1 needs boss=yes",
                "@2 needs child=6", "@2 needs part=EVENING event=e1", "@3 needs weekday=SAT day=+3", "@4 needs never=MESSENGER"};
        PoolRead r = read(annotated("x", FIRST, needs));
        assertEquals(List.of(), r.errors());
        List<Annotation> a = r.conversations().get(0).annotations();
        assertEquals(new NeedNote(2, NeedNote.Kind.CHILD, "6", null, 0), a.get(3));
        assertEquals(new NeedNote(2, NeedNote.Kind.PART, "EVENING", "e1", 0), a.get(4));
        assertEquals(new NeedNote(3, NeedNote.Kind.WEEKDAY, "SAT", null, 3), a.get(5));
        assertArrayEquals(needs, a.stream().map(AnnotationLines::of).toArray(String[]::new));
        for (String bad : List.of("@1 needs fact=UNICORN", "@1 needs boss=no", "@1 needs child=61", "@1 needs child=x",
                "@1 needs part=EVENING", "@1 needs part=EVENING event=zz", "@1 needs weekday=SAT", "@1 needs never=OTHER",
                "@1 needs boss=yes child=3", "@1 needs colour=red", "@1 needs")) {
            assertRejected(annotated("x", FIRST, bad), bad);
        }
    }

    @Test
    void aBlankLineBeforeTheFormatLineIsAccepted() {
        assertEquals(2, read("\n\n" + annotated("x", FIRST, "@1 days kind=ANY")).conversations().get(0).format());
        assertRejected(annotated("x", FIRST, "@1 days kind=ANY") + "#format 2\n", "a format line after the start");
    }

    @Test
    void readsEveryKindOfAnnotation() {
        PoolRead r = read(annotated("nl-1-1", FIRST, Arrays.copyOf(EVERY_KIND, 7)));
        assertEquals(List.of(), r.errors());
        List<Annotation> a = r.conversations().get(0).annotations();
        assertEquals(new EventNote(1, "e1", EventKind.MEETUP, List.of("B", "OWN_CHILD"), '\0', null, 0, null, null,
                Set.of(Trace.CALL, Trace.PAYMENT_SMS, Trace.CALENDAR, Trace.PARCEL_SMS, Trace.PHOTO)), a.get(0));
        assertEquals(new DayNote(2, Set.of(DayKind.WORKDAY, DayKind.HOLIDAY), Set.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                Set.of(Month.JANUARY, Month.DECEMBER)), a.get(1));
        assertEquals(new RoleNote(2, Slot.NAME_OTHER, Role.COLLEAGUE), a.get(2));
        assertEquals(new ChangeNote(2, "NEW_JOB", "A"), a.get(3));
        assertEquals(new MoneyNote(4, "12.50", 'A', "B"), a.get(4));
        assertEquals(new MoneyNote(4, "80", 'A', "BANK"), a.get(5));
        assertEquals(new MediaNote(5, MediaNote.Kind.PHOTO, 'B', "e1"), a.get(6));
    }

    @Test
    void aStickerOrLinkNoteNeedsNoEventAndAPhotoNoteDoes() {
        List<Annotation> a = read(annotated("nl-1-1", FIRST, EVERY_KIND)).conversations().get(0).annotations();
        assertEquals(new MediaNote(5, MediaNote.Kind.STICKER, 'B', null), a.get(9));
        assertEquals(new MediaNote(6, MediaNote.Kind.LINK, 'A', "e1"), a.get(10));
        assertRejected(annotated("x", FIRST, "@5 media PHOTO by=B"), "a photo note without its event");
        assertRejected(annotated("x", FIRST, "@5 media VIDEO by=B"), "a video note without its event");
        assertRejected(annotated("x", FIRST, "@5 media STICKER by=B event=e9"), "a sticker note of an event that does not exist");
        assertRejected(annotated("x", FIRST, "@5 media LINK event=e1"), "a link note without its side");
    }

    @Test
    void formatOneStillReads() {
        PoolRead r = read(oneToOne("en-1-1", 15));
        assertEquals(List.of(), r.errors());
        assertEquals(1, r.conversations().get(0).format());
        assertEquals(List.of(), r.conversations().get(0).annotations());
        PoolRead stated = read("#format 1\n" + oneToOne("en-1-1", 15));
        assertEquals(List.of(), stated.errors());
        assertEquals(1, stated.conversations().get(0).format());
    }

    @Test
    void anAnnotationInAFormatOneFileIsRefused() {
        assertRejected(oneToOne("x", 15) + "@1 days kind=ANY\n", "an annotation without #format 2");
        assertEquals(1, read("#format 3\n" + oneToOne("x", 15)).errors().size(), "an unknown format is one error");
    }

    @Test
    void annotationOfAMissingMessageSkipsTheConversation() {
        PoolRead r = read("#format 2\n" + conv("bad", FIRST, "@999 days kind=ANY") + conv("good", FIRST, "@1 days kind=ANY"));
        assertEquals(List.of("good"), r.conversations().stream().map(PoolConversation::id).toList());
        assertEquals(1, r.errors().size(), r.errors().toString());
        assertTrue(r.errors().get(0).startsWith("line "), r.errors().get(0));
        assertTrue(r.errors().get(0).contains("@999"), r.errors().get(0));
        assertRejected(annotated("x", FIRST, "@0 days kind=ANY"), "message 0");
    }

    @Test
    void timePhraseMustOccurInItsMessage() {
        assertEquals(1, read(annotated("x", FIRST, "@1 time \"morgen\" day=+1")).conversations().size());
        assertRejected(annotated("x", FIRST, "@1 time \"overmorgen\" day=+2"), "a phrase the message lacks");
        assertRejected(annotated("x", FIRST, "@2 time \"morgen\" day=+1"), "a phrase of another message");
        assertRejected(annotated("x", FIRST, "@1 time morgen day=+1"), "a phrase without quotes");
    }

    @Test
    void unknownAnnotationKindIsAnError() {
        assertRejected(annotated("x", FIRST, "@1 mood happy"), "unknown kind");
        assertRejected(annotated("x", FIRST, "@1"), "no kind");
        assertRejected(annotated("x", FIRST, "@1 days kind=ANY colour=red"), "unknown key");
        assertRejected(annotated("x", FIRST, "@1 days kind=NEVER"), "unknown day kind");
        assertRejected(annotated("x", FIRST, "@1 event e1 PARTY day=0"), "unknown event kind");
        assertRejected(annotated("x", FIRST, "@1 event e1 MEETUP"), "no day");
        assertRejected(annotated("x", FIRST, "@1 event e1 MEETUP day=0 leaves=PIGEON"), "unknown trace word");
        assertRejected(annotated("x", FIRST, "@1 presence B where=MOON day=0"), "unknown place");
        assertRejected(annotated("x", FIRST, "@1 role PLACE_CAFE=COLLEAGUE"), "a role for a place slot");
        assertRejected(annotated("x", FIRST, "@1 change RETIRE who=A"), "unknown change");
        assertRejected(annotated("x", FIRST, "@1 money slot=AMOUNT value=1,5 from=A to=B"), "a decimal with a comma");
        assertRejected(annotated("x", FIRST, "@1 time \"morgen\" day=+1 at=25:00"), "a time outside the day");
        assertRejected(annotated("x", FIRST, "@1 time \"morgen\" day=+1 day=+2"), "a key twice");
        assertRejected(annotated("x", FIRST, "@1 time \"morgen\" day=+9999"), "a day offset out of bounds");
    }

    @Test
    void aMessageAfterAnAnnotationIsRefused() {
        assertRejected(annotated("x", FIRST, "@1 days kind=ANY", "0 11:00 A te laat"), "a message after the annotations");
    }

    @Test
    void oversizedLineIsRefused() {
        String huge = "@1 days kind=" + "ANY,".repeat(250_000) + "ANY";
        assertTrue(huge.length() > 1_000_000, "the line is over a million characters");
        PoolRead r = read("#format 2\n" + conv("huge", FIRST, huge) + conv("next", FIRST, "@1 days kind=ANY"));
        assertEquals(List.of("next"), r.conversations().stream().map(PoolConversation::id).toList());
        assertEquals(1, r.errors().size(), r.errors().toString());
        assertTrue(r.errors().get(0).startsWith("line "), r.errors().get(0));
    }

    @Test
    void anAnnotationLineIsAtMostOneThousandCharacters() {
        String thousand = "@1 days kind=" + "ANY,".repeat(246) + "ANY";
        String over = "@1 days kind=" + "ANY,".repeat(239) + "SCHOOL_DAY,SCHOOL_DAY,SCHOOL_DAY";
        assertEquals(1000, thousand.length());
        assertEquals(1001, over.length());
        assertEquals(1, read(annotated("x", FIRST, thousand)).conversations().size());
        assertRejected(annotated("x", FIRST, over), "1001 characters");
    }

    @Test
    void tooManyAnnotationsAreRefused() {
        String[] notes = new String[201];
        Arrays.fill(notes, "@1 days kind=ANY");
        assertRejected(annotated("x", FIRST, notes), "201 annotations");
        assertEquals(1, read(annotated("x", FIRST, Arrays.copyOf(notes, 200))).conversations().size());
    }

    @Test
    void badIdIsRefused() {
        assertEquals(1, read(annotated("x", FIRST, "@1 event a1b2c3d4e5f6 MEETUP day=0")).conversations().size());
        assertRejected(annotated("x", FIRST, "@1 event E1 MEETUP day=0"), "an upper case id");
        assertRejected(annotated("x", FIRST, "@1 event a-b MEETUP day=0"), "a hyphen");
        assertRejected(annotated("x", FIRST, "@1 event a1b2c3d4e5f6g MEETUP day=0"), "13 characters");
        assertRejected(annotated("x", FIRST, "@1 event e1 MEETUP day=0", "@2 event e1 MEETUP day=0"), "an id twice");
    }

    @Test
    void referencesMustResolve() {
        assertRejected(annotated("x", FIRST, "@1 media PHOTO by=B event=e9"), "a media note of an event that does not exist");
        assertRejected(annotated("x", FIRST, "@1 presence F where=HOME day=0"), "a side the conversation lacks");
        assertRejected(annotated("x", FIRST, "@1 event e1 MEETUP who=F day=0"), "a who that is no side");
        assertRejected(annotated("x", FIRST, "@1 money slot=AMOUNT value=5 from=A to=F"), "a payee that is no side");
    }
}
