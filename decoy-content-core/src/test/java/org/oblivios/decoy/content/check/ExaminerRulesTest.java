// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.oblivios.decoy.content.check.RuleFixtures.NOW;
import static org.oblivios.decoy.content.check.RuleFixtures.ago;
import static org.oblivios.decoy.content.check.RuleFixtures.bare;
import static org.oblivios.decoy.content.check.RuleFixtures.contact;
import static org.oblivios.decoy.content.check.RuleFixtures.firstWord;
import static org.oblivios.decoy.content.check.RuleFixtures.number;
import static org.oblivios.decoy.content.check.RuleFixtures.outgoing;
import static org.oblivios.decoy.content.check.RuleFixtures.people;
import static org.oblivios.decoy.content.check.RuleFixtures.persona;
import static org.oblivios.decoy.content.check.RuleFixtures.planted;
import static org.oblivios.decoy.content.check.RuleFixtures.thread;
import static org.oblivios.decoy.content.check.RuleFixtures.with;


import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.surface.MailMessage;
import org.oblivios.decoy.content.persona.PersonaProfile.Transport;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.surface.BluetoothPair;
import org.oblivios.decoy.content.surface.BrowserPlan;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.CalendarPlan;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.CallType;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.Cookie;
import org.oblivios.decoy.content.surface.MailPlan;
import java.util.Set;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;
import org.oblivios.decoy.content.surface.MediaPlan;
import org.oblivios.decoy.content.surface.Note;
import java.util.Optional;
import org.oblivios.decoy.content.surface.NetworkPlan;
import org.oblivios.decoy.content.surface.People;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.surface.SmsThread;
import org.oblivios.decoy.content.surface.Visit;
import org.oblivios.decoy.content.surface.Voicemail;
import java.util.Locale;

class ExaminerRulesTest {
    private static int count(ContentPlan p, String id) {
        return planted(p).only(id).size();
    }

    private static List<Contact> one() {
        return List.of(contact("c1", "Sam Example", number(1)));
    }

    /** Two camera photos in Utrecht and Rotterdam, about 48 km apart, {@code minutes} apart. */
    private static ContentPlan twoPlaces(int minutes) {
        return with(bare(), new MediaPlan(List.of(RuleFixtures.photo(52.09, 5.12, ago(9, 0)),
                RuleFixtures.photo(51.92, 4.48, ago(9, 0).plus(Duration.ofMinutes(minutes)))), List.of()));
    }

    @Test
    void twoPlacesTooFarApartIsReported() {
        assertEquals(1, count(twoPlaces(10), "T-ONE-PLACE"));
    }

    @Test
    void aJourneyThatFitsPasses() {
        assertEquals(0, count(twoPlaces(45), "T-ONE-PLACE"));
    }

    /** Two camera photos in Utrecht and Barcelona, some 1200 km apart, {@code minutes} apart. */
    private static ContentPlan twoCountries(int minutes) {
        return with(bare(), new MediaPlan(List.of(RuleFixtures.photo(52.09, 5.12, ago(9, 0)),
                RuleFixtures.photo(41.39, 2.17, ago(9, 0).plus(Duration.ofMinutes(minutes)))), List.of()));
    }

    @Test
    void aFlightExplainsAFarJump() {
        assertEquals(0, count(twoCountries(300), "T-ONE-PLACE"));
        // no flight does it in two hours, with the way to the airport and back
        assertEquals(1, count(twoCountries(120), "T-ONE-PLACE"));
    }

    @Test
    void sameLabelTwiceIsReported() {
        ContentPlan twice = with(bare(), people(List.of(contact("c1", "Sam Example", number(1)),
                contact("c2", "Sam Example", number(2))), List.of(), List.of()));
        assertEquals(1, count(twice, "N-DISTINCT"));
        ContentPlan alone = with(bare(), people(List.of(contact("c1", "Sam", number(1)),
                contact("c2", "Sam Example", number(2))), List.of(), List.of()));
        assertEquals(1, count(alone, "N-DISTINCT"), "a given name alone beside another label of that name");
        ContentPlan distinct = with(bare(), people(List.of(contact("c1", "Sam Example", number(1)),
                contact("c2", "Sam Other", number(2))), List.of(), List.of()));
        assertEquals(0, count(distinct, "N-DISTINCT"));
    }

    @Test
    void taggedTextIsJudgedByItsTag() {
        java.util.Set<org.oblivios.decoy.content.persona.PersonaProfile.Fact> car = java.util.Set.of(org.oblivios.decoy.content.persona.PersonaProfile.Fact.CAR);
        // whatever its words, a title tagged CAR is reported for a persona without a car, and a title of any words that is untagged is not
        CalendarPlan tagged = new CalendarPlan(List.of(RuleFixtures.event("Tagged", ago(5, 0), false, car)), List.of(), List.of());
        CalendarPlan untagged = new CalendarPlan(List.of(RuleFixtures.event("Car service", ago(5, 0), false)), List.of(), List.of());
        Persona noCar = persona(b -> b.transport(Transport.BIKE));
        Persona hasCar = persona(b -> b.transport(Transport.CAR));
        assertEquals(1, count(with(bare(noCar), tagged), "F-PRESUMES"));
        assertEquals(0, count(with(bare(hasCar), tagged), "F-PRESUMES"));
        assertEquals(0, count(with(bare(noCar), untagged), "F-PRESUMES"));
    }

    @Test
    void twoOperatorsAreReported() {
        List<SmsThread> threads = new ArrayList<>();
        Checks.packOf(bare().persona()).senders(SenderKind.OPERATOR).stream().limit(2)
                .forEach(s -> threads.add(thread(s.name(), "x")));
        assertEquals(1, count(with(bare(), people(List.of(), List.of(), threads)), "S-ONE"));
        assertEquals(0, count(with(bare(), people(List.of(), List.of(), threads.subList(0, 1))), "S-ONE"));
    }

    @Test
    void photoMarkerInABodyIsReported() {
        assertTrue(count(with(bare(), people(one(), List.of(), List.of(thread(number(1), "look [photo]")))), "M-RAW") > 0);
        assertEquals(0, count(with(bare(), people(one(), List.of(), List.of(thread(number(1), "look at this photo")))), "M-RAW"));
    }

    private static List<Call> tenCalls(boolean exact) {
        List<Call> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Instant at = NOW.minus(Duration.ofDays(i + 1)).minusSeconds(3_600L * i);
            calls.add(RuleFixtures.call(number(1), exact ? at : at.minusSeconds(13).minusMillis(250 + i), 60, CallType.INCOMING));
        }
        return calls;
    }

    @Test
    void exactMinutesAreReported() {
        assertTrue(count(with(bare(), people(one(), tenCalls(true), List.of())), "G-CLOCK") > 0);
    }

    @Test
    void millisecondsPass() {
        assertEquals(0, count(with(bare(), people(one(), tenCalls(false), List.of())), "G-CLOCK"));
    }

    @Test
    void noUnansweredOutgoingIsReported() {
        assertEquals(1, count(with(bare(), people(one(), outgoing(20, 45), List.of())), "C-CALLS"));
        List<Call> oneUnanswered = new ArrayList<>(outgoing(19, 45));
        oneUnanswered.addAll(outgoing(1, 0));
        assertEquals(0, count(with(bare(), people(one(), oneUnanswered, List.of())), "C-CALLS"));
    }

    @Test
    void voicemailWithoutMissedCallIsReported() {
        Instant at = ago(6, 0);
        People alone = new People(one(), List.of(), List.of(), List.of(RuleFixtures.voicemail(number(1), at, 20)), List.of());
        assertEquals(1, count(with(bare(), alone), "C-CALLS"));
        People missed = new People(one(), List.of(RuleFixtures.call(number(1), at.minusSeconds(90), 0, CallType.MISSED)),
                List.of(), List.of(RuleFixtures.voicemail(number(1), at, 20)), List.of());
        assertEquals(0, count(with(bare(), missed), "C-CALLS"));
    }

    @Test
    void missedCallsThatNobodyReturnsAreReported() {
        List<Call> never = RuleFixtures.missed(10, false);
        assertEquals(1, count(with(bare(), people(one(), never, List.of())), "C-CALLS"));
        assertEquals(0, count(with(bare(), people(one(), RuleFixtures.missed(10, true), List.of())), "C-CALLS"));
        assertEquals(0, count(with(bare(), people(one(), never.subList(0, 9), List.of())), "C-CALLS"), "too few to judge");
    }

    @Test
    void monthlyMinutesOutsideTheRangeAreReported() {
        assertEquals(1, count(with(bare(), people(one(), outgoing(90, 3600), List.of())), "C-VOLUME"));
        assertEquals(1, count(with(bare(), people(one(), outgoing(90, 1), List.of())), "C-VOLUME"));
        assertEquals(0, count(with(bare(), people(one(), outgoing(90, 120), List.of())), "C-VOLUME"));
        assertEquals(0, count(with(bare(), people(one(), outgoing(30, 3600), List.of())), "C-VOLUME"), "too short a log to judge");
    }

    @Test
    void reservedDomainIsReported() {
        BrowserPlan browser = new BrowserPlan(List.of(RuleFixtures.visit("shop.test", "https://shop.test/x", ago(3, 0)),
                RuleFixtures.visit("mytest.nl", "https://mytest.nl/example.company", ago(3, 1))),
                List.of(RuleFixtures.cookie("www.example.org", "id", NOW.plus(Duration.ofDays(30)))), List.of(), List.of());
        var self = org.oblivios.decoy.content.origin.Origin.world("self");
        MailPlan mail = new MailPlan(List.of(RuleFixtures.mail("news@example.com", "x", "x", ago(3, 2), self),
                RuleFixtures.mail("Shop", "x", "see http://a.invalid/b.", ago(3, 3), self)), Optional.empty());
        // the visit, the cookie, the sender and the address in the text; a name that only holds such a word is none
        assertEquals(4, count(with(bare(), browser, mail), "M-RESERVED"));
    }

    @Test
    void expiredCookieIsReported() {
        assertEquals(1, count(with(bare(), new BrowserPlan(List.of(), List.of(RuleFixtures.cookie("nu.nl", "id", NOW.minusSeconds(60))),
                List.of(), List.of())), "E-STALE"));
        assertEquals(0, count(with(bare(), new BrowserPlan(List.of(), List.of(RuleFixtures.cookie("nu.nl", "id", NOW.plus(Duration.ofDays(30)))),
                List.of(), List.of())), "E-STALE"));
    }

    /** The N-NUMBER reports of the bare plan with this contact. */
    private static List<String> numberReports(String contactNumber) {
        People people = people(List.of(contact("c1", "Sam Example", contactNumber)), List.of(), List.of());
        return planted(with(bare(), people)).only("N-NUMBER").stream().map(Violation::detail).toList();
    }

    @Test
    void invalidNumberIsReported() {
        assertEquals(List.of(), numberReports(number(1)));
        assertEquals(1, numberReports("+3199123").size());
    }

    @Test
    void tollFreeNumberIsReported() {
        assertEquals(1, numberReports("+318001234").size());
    }

    @Test
    void everyViewOfANumberIsRead() {
        People people = new People(List.of(),
                List.of(RuleFixtures.call("+3199001", ago(3, 0), 5, CallType.INCOMING)),
                List.of(thread("+3199002", "x"), thread("Bank", "x"), thread(number(1) + ";+3199003", "x")),
                List.of(RuleFixtures.voicemail("+3199004", ago(4, 0), 20)), List.of());
        assertEquals(4, count(with(bare(), people), "N-NUMBER"));
    }

    /** A company may send from a short code of its own (Simyo, 1210); any other short number of a thread is still reported. */
    @Test
    void aShortCodeOfASenderOfTheCountryIsNoPersonsNumber() {
        People people = new People(List.of(), List.of(), List.of(
                RuleFixtures.smsThread("1210", SenderKind.OPERATOR, List.of(RuleFixtures.sms(ago(3, 0), true, "x", null)),
                        List.of()),
                RuleFixtures.smsThread("9999", SenderKind.OPERATOR, List.of(RuleFixtures.sms(ago(3, 0), true, "x", null)),
                        List.of())), List.of(), List.of());
        assertEquals(1, count(with(bare(), people), "N-NUMBER"));
    }

    @Test
    void aPhoneThatIsTooTidyIsReported() {
        // no contact unused
        assertEquals(1, count(RuleFixtures.tidy(20, 20), "G-TIDY"));
    }

    @Test
    void aPhoneWithLooseEndsPasses() {
        assertEquals(0, count(RuleFixtures.tidy(20, 17), "G-TIDY"));
    }

    /** A contact with an address and no number cannot be called: it is no loose end (the draw counts people with a phone). */
    @Test
    void aContactWithoutANumberIsNotCountedUnused() {
        assertEquals(0, count(RuleFixtures.tidy(20, 17, 10), "G-TIDY"));
    }

    @Test
    void aPhoneWithTooFewItemsIsNotJudged() {
        assertEquals(0, count(RuleFixtures.tidy(5, 5), "G-TIDY"));
    }

    @Test
    void messagesWhoseCauseShowsNowhereAreReported() {
        String name = RuleFixtures.sender(SenderKind.PARCEL);
        List<SmsMessage> texts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            texts.add(RuleFixtures.sms(ago(3 + i, 0), true, "x", null));
        }
        People people = new People(List.of(), List.of(),
                List.of(RuleFixtures.smsThread(name, SenderKind.PARCEL, texts, List.of())), List.of(), List.of());
        assertEquals(1, count(with(bare(), people), "G-TIDY"));
        String site = name.toLowerCase(Locale.ROOT).replace(" ", "") + ".nl";
        BrowserPlan seen = new BrowserPlan(List.of(RuleFixtures.visit(site, "https://" + site + "/", ago(4, 0))), List.of(), List.of(), List.of());
        assertEquals(0, count(with(bare(), people, seen), "G-TIDY"));
    }

    /** A parcel has its cause in an order: a mail of a shop shortly before the carrier's message shows it. */
    @Test
    void aCarrierMessageIsExplainedByAShopMailBefore() {
        List<SmsMessage> texts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            texts.add(RuleFixtures.sms(ago(3 + i, 0), true, "x", null));
        }
        People people = new People(List.of(), List.of(), List.of(RuleFixtures.smsThread(
                RuleFixtures.sender(SenderKind.PARCEL), SenderKind.PARCEL, texts, List.of())), List.of(), List.of());
        String shop = RuleFixtures.sender(SenderKind.SHOP);
        assertEquals(0, count(with(bare(), people, shopMail(shop, ago(23, 0))), "G-TIDY"), "ordered shortly before");
        assertEquals(1, count(with(bare(), people, shopMail(shop, ago(60, 0))), "G-TIDY"), "ordered long before");
        assertEquals(1, count(with(bare(), people, shopMail(shop, ago(1, 0))), "G-TIDY"), "ordered after");
    }

    @Test
    void aCompanyShowsByTheDomainOfItsSite() {
        MailPlan mail = mailsFrom("VodafoneZiggo");
        assertEquals(1, count(with(bare(), mail), "G-TIDY"));
        BrowserPlan seen = new BrowserPlan(List.of(RuleFixtures.visit("vodafone.nl", "https://www.vodafone.nl/", ago(4, 0))),
                List.of(), List.of(), List.of());
        assertEquals(0, count(with(bare(), mail, seen), "G-TIDY"));
    }

    /**
     * The operator's welcome abroad is caused by crossing the border: no page, login or order goes before it (the harness
     * plan with three summers abroad, 3 of 23). A code of the operator still has its cause in a login.
     */
    @Test
    void anOperatorsWelcomeAbroadNeedsNoCauseOnThePhone() {
        String operator = RuleFixtures.sender(SenderKind.OPERATOR);
        for (String body : List.of("x", "x 123456")) {
            List<SmsMessage> texts = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                texts.add(RuleFixtures.sms(ago(3 + i, 0), true, body, null));
            }
            People people = new People(List.of(), List.of(),
                    List.of(RuleFixtures.smsThread(operator, SenderKind.OPERATOR, texts, List.of())), List.of(), List.of());
            assertEquals(body.equals("x") ? 0 : 1, count(with(bare(), people), "G-TIDY"), body);
        }
    }

    /** A shop's mail has its cause in an order, which S-CAUSE judges; an old newsletter shows in no 90 days of history. */
    @Test
    void aShopsMailIsLeftToItsCause() {
        assertEquals(0, count(with(bare(), mailsFrom(RuleFixtures.sender(SenderKind.SHOP))), "G-TIDY"));
    }

    private static MailPlan mailsFrom(String company) {
        List<MailMessage> mails = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            mails.add(RuleFixtures.mail(company, "x", "x", ago(3 + i, 0), Origin.world("self")));
        }
        return new MailPlan(mails, Optional.empty());
    }

    private static MailPlan shopMail(String shop, Instant at) {
        return new MailPlan(List.of(RuleFixtures.mail(shop, "x", "x", at, Origin.world("self"))), Optional.empty());
    }

    @Test
    void localBluetoothAddressIsReported() {
        assertEquals(1, count(with(bare(), new NetworkPlan(List.of(), List.of(new BluetoothPair("Speaker", "02:11:22:33:44:55", 1048, ago(9, 0),
                org.oblivios.decoy.content.origin.Origin.world("self"))))),
                "H-HARDWARE"));
        assertEquals(0, count(with(bare(), new NetworkPlan(List.of(), List.of(new BluetoothPair("Speaker", "00:1A:7D:33:44:55", 1048, ago(9, 0),
                org.oblivios.decoy.content.origin.Origin.world("self"))))),
                "H-HARDWARE"));
    }

    @Test
    void platformValuesComeFromTheDevice() {
        org.oblivios.decoy.content.DeviceFacts f = bare().facts();
        java.util.function.BiFunction<String, String, ContentPlan> device = (name, tone) -> with(bare(),
                new org.oblivios.decoy.content.surface.DevicePlan(name, List.of("nl"), List.of(), List.of(), tone, null, null, java.util.Map.of(),
                        "off", org.oblivios.decoy.content.origin.Origin.world("self")));
        assertEquals(0, count(device.apply(f.defaultDeviceName(), f.defaultRingtone()), "G-PLATFORM"));
        assertEquals(1, count(device.apply("Ada's phone", f.defaultRingtone()), "G-PLATFORM"));
        assertEquals(1, count(device.apply(f.defaultDeviceName(), "No such tone"), "G-PLATFORM"));
    }

    @Test
    void foreignLanguageTextIsReportedOutsideServiceSenders() {
        Persona nlOnly = persona(b -> b.languages(List.of("nl")).mixLanguage(""));
        Persona bilingual = persona(b -> b.languages(List.of("nl", "en")).mixLanguage(""));
        var self = org.oblivios.decoy.content.origin.Origin.world("self");

        MediaItem englishDoc = new MediaItem(MediaKind.DOCUMENT, "Receipt_from_the_order.pdf", ago(3, 0), ago(3, 0).plusMillis(15),
                "doc:1", null, 0, 0, false, null, null, null, Set.of(), "", null, self);
        MediaItem fallbackDownload = new MediaItem(MediaKind.DOWNLOAD, "download (1).pdf", ago(3, 0), ago(3, 0).plusMillis(15),
                "download:1", null, 0, 0, false, null, null, null, Set.of(), "", null, self);
        CalEvent englishTitle = RuleFixtures.event("Meeting with the team at home", ago(4, 0), false);
        CalEvent nlTitle = RuleFixtures.event("Vergadering met het team op kantoor", ago(4, 0), false);
        Note englishNote = RuleFixtures.note("Buy the groceries before the trip", ago(5, 0), false);

        assertEquals(1, count(with(bare(nlOnly), new MediaPlan(List.of(englishDoc), List.of())), "L-LANGUAGE"));
        assertEquals(0, count(with(bare(nlOnly), new MediaPlan(List.of(fallbackDownload), List.of())), "L-LANGUAGE"));
        assertEquals(1, count(with(bare(nlOnly), new CalendarPlan(List.of(englishTitle), List.of(), List.of())), "L-LANGUAGE"));
        assertEquals(0, count(with(bare(nlOnly), new CalendarPlan(List.of(nlTitle), List.of(), List.of())), "L-LANGUAGE"));
        assertEquals(1, count(with(bare(nlOnly), new CalendarPlan(List.of(), List.of(), List.of(englishNote))), "L-LANGUAGE"));
        assertEquals(0, count(with(bare(bilingual), new CalendarPlan(List.of(englishTitle), List.of(), List.of(englishNote))), "L-LANGUAGE"));

        // Service sender text is outside L-LANGUAGE
        ContentPlan senderEnglish = with(bare(nlOnly), people(List.of(), List.of(),
                List.of(RuleFixtures.smsThread(RuleFixtures.sender(SenderKind.PARCEL), SenderKind.PARCEL,
                        List.of(RuleFixtures.sms(ago(2, 0), true, "Your package will be delivered at the door", null)), List.of()))));
        assertEquals(0, count(senderEnglish, "L-LANGUAGE"));
    }
}
