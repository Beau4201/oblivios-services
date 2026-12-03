// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.oblivios.decoy.content.check.RuleFixtures.NOW;
import static org.oblivios.decoy.content.check.RuleFixtures.ago;
import static org.oblivios.decoy.content.check.RuleFixtures.bare;
import static org.oblivios.decoy.content.check.RuleFixtures.chronicle;
import static org.oblivios.decoy.content.check.RuleFixtures.contact;
import static org.oblivios.decoy.content.check.RuleFixtures.number;
import static org.oblivios.decoy.content.check.RuleFixtures.people;
import static org.oblivios.decoy.content.check.RuleFixtures.persona;
import static org.oblivios.decoy.content.check.RuleFixtures.planted;
import static org.oblivios.decoy.content.check.RuleFixtures.with;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.check.rules.GSignature;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Sender;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.data.NameData;
import org.oblivios.decoy.content.data.SiteData;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.persona.PersonaProfile.JobKind;
import org.oblivios.decoy.content.persona.SiblingAnswer;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.surface.Alarm;
import org.oblivios.decoy.content.surface.BluetoothPair;
import org.oblivios.decoy.content.surface.BrowserPlan;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.CalendarPlan;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.CallType;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.Cookie;
import org.oblivios.decoy.content.surface.MailPlan;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;
import org.oblivios.decoy.content.surface.MediaPlan;
import org.oblivios.decoy.content.surface.NetworkPlan;
import org.oblivios.decoy.content.surface.Note;
import org.oblivios.decoy.content.surface.People;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.surface.SmsThread;
import org.oblivios.decoy.content.surface.SystemApps;
import org.oblivios.decoy.content.surface.UsagePlan;
import org.oblivios.decoy.content.surface.UsageSession;
import org.oblivios.decoy.content.surface.VaultEntry;
import org.oblivios.decoy.content.surface.VaultPlan;
import org.oblivios.decoy.content.surface.Visit;
import org.oblivios.decoy.content.surface.Voicemail;
import org.oblivios.decoy.content.surface.WifiNetwork;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.world.WorldPlace;

/** The findings of the whole-branch review of 2026-12-03 that are about a rule, one test for each. */
class ReviewRuleFindingsTest {
    private static final Origin SELF = Origin.world("self");

    private static List<String> reported(ContentPlan p, String id) {
        return planted(p).only(id).stream().map(Violation::detail).toList();
    }

    private static long matching(ContentPlan p, String id, String part) {
        return reported(p, id).stream().filter(d -> d.contains(part)).count();
    }

    // ---- T-USAGE ------------------------------------------------------------------------------------------

    private static UsageSession stay(String pkg, Instant start, int seconds, Origin origin) {
        return new UsageSession(start, seconds, pkg, origin);
    }

    private static List<String> usage(List<SmsThread> threads, List<Event> events, List<MediaItem> media, UsageSession... stays) {
        return reported(with(bare(), chronicle(events.toArray(Event[]::new)), people(List.of(), List.of(), threads),
                new MediaPlan(media, List.of()), new UsagePlan(List.of(stays), Map.of())), "T-USAGE");
    }

    private static List<SmsThread> sent(Instant at) {
        return List.of(RuleFixtures.smsThread(number(1), null, List.of(RuleFixtures.sms(at, false, "x", null)), List.of()));
    }

    /** B-01: every outgoing message of a plan names a person of the world, and none of them was judged. */
    @Test
    void aMessageSentNeedsTheMessagingAppOpenBeforeIt() {
        Instant at = ago(3, 0);
        List<String> found = usage(sent(at), List.of(), List.of());
        assertEquals(1, found.size(), "" + found);
        assertTrue(found.get(0).contains("a message sent"), found.get(0));
        assertEquals(List.of(), usage(sent(at), List.of(), List.of(), stay(SystemApps.MESSAGING, at.minusSeconds(4), 30, SELF)));
    }

    /** A later message of a chat goes while the app is still in front: it needs no stay of its own. */
    @Test
    void aMessageSentWhileTheMessagingAppIsInFrontPasses() {
        Instant at = ago(3, 0);
        List<SmsThread> chat = List.of(RuleFixtures.smsThread(number(1), null,
                List.of(RuleFixtures.sms(at, false, "x", null), RuleFixtures.sms(at.plusSeconds(40), false, "y", null)), List.of()));
        assertEquals(List.of(), usage(chat, List.of(), List.of(), stay(SystemApps.MESSAGING, at.minusSeconds(4), 60, SELF)));
        assertEquals(1, usage(chat, List.of(), List.of(), stay(SystemApps.MESSAGING, at.minusSeconds(4), 30, SELF)).size());
    }

    /** T3: the messaging app opens for a message of the store only. */
    @Test
    void aStayOfTheMessagingAppWithoutAMessageIsReported() {
        List<String> found = usage(List.of(), List.of(), List.of(), stay(SystemApps.MESSAGING, ago(3, 0), 30, SELF));
        assertEquals(1, found.size(), "" + found);
        assertTrue(found.get(0).contains("with no message"), found.get(0));
    }

    /** B-17: a stay of the browser that no visit, search or download is behind. */
    @Test
    void aStayOfTheBrowserWithNothingBehindItIsReported() {
        List<String> found = usage(List.of(), List.of(), List.of(), stay(SystemApps.BROWSER, ago(3, 0), 30, SELF));
        assertEquals(1, found.size(), "" + found);
        Event search = RuleFixtures.caused("s", EventKind.ORDER, ago(3, 0), "x", SELF, Trace.SEARCH);
        assertEquals(List.of(), usage(List.of(), List.of(search), List.of(),
                stay(SystemApps.BROWSER, ago(3, 0).minusSeconds(3), 30, Origin.event("s"))));
    }

    /** T4: the camera is not in front for an event of which the gallery holds no photo. */
    @Test
    void aStayOfTheCameraWithoutAPhotoIsReported() {
        Instant at = ago(3, 0);
        Event e = RuleFixtures.caused("ph", EventKind.ERRAND, at, "x", SELF, Trace.PHOTO);
        UsageSession camera = stay(SystemApps.CAMERA, at.minusSeconds(3), 30, Origin.event("ph"));
        List<String> found = usage(List.of(), List.of(e), List.of(), camera);
        assertEquals(1, found.size(), "" + found);
        assertTrue(found.get(0).contains("no photo"), found.get(0));
        MediaItem photo = new MediaItem(MediaKind.CAMERA_CHOSEN, "PXL_u.jpg", at.plusSeconds(5), at.plusSeconds(7), "/sdcard/u.jpg",
                null, 0, 0, true, null, null, null, Set.of(), "", null, Origin.event("ph"));
        assertEquals(List.of(), usage(List.of(), List.of(e), List.of(photo), camera));
    }

    // ---- G-SIGNATURE --------------------------------------------------------------------------------------

    /** B-06: an all-day entry is stored at midnight UTC, which is the day before west of Greenwich. */
    @Test
    void aPublicHolidayIsNoSignatureWestOfGreenwich() {
        PersonaInputs west = new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZoneId.of("America/New_York"),
                Locale.forLanguageTag("nl-NL"));
        Persona p = TestSetup.derive(Seed.of(11, 11), PersonaProfile.builder(west).languages(List.of("nl")).build(), 2026);
        ContentPlan kingsDay = with(bare(), new CalendarPlan(List.of(RuleFixtures.event("Koningsdag",
                Instant.parse("2026-04-27T00:00:00Z"), true)), List.of(), List.of()));
        PhoneViews v = PhoneViews.of(kingsDay);
        List<Violation> out = new ArrayList<>();
        new GSignature().check(List.of(v, v, v), List.of(p, p, p), out);
        assertEquals(List.of(), out.stream().filter(x -> x.detail().startsWith("titles")).toList());
    }

    // ---- N-CREATED ----------------------------------------------------------------------------------------

    /** B-16: a number that wrote before it was saved shows as a bare number in the messages, as one that rang does. */
    @Test
    void aContactMadeAfterItsFirstMessageIsReported() {
        List<SmsThread> threads = List.of(RuleFixtures.smsThread(number(1), null,
                List.of(RuleFixtures.sms(ago(60, 0), true, "x", null)), List.of()));
        assertEquals(1, reported(with(bare(), people(List.of(contact("c1", "Sam Example", number(1))), List.of(), threads)),
                "N-CREATED").size());
        List<SmsThread> group = List.of(RuleFixtures.smsThread(number(2) + ";" + number(1), null,
                List.of(RuleFixtures.sms(ago(60, 0), true, "x", "c2")), List.of("c2", "c1")));
        assertEquals(1, reported(with(bare(), people(List.of(contact("c1", "Sam Example", number(1))), List.of(), group)),
                "N-CREATED").size());
    }

    // ---- C-CLOSENESS --------------------------------------------------------------------------------------

    private static List<Call> calls(int contact, int n) {
        List<Call> out = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            out.add(RuleFixtures.call(number(contact), ago(1 + k, contact), 60, CallType.OUTGOING));
        }
        return out;
    }

    private static long partnerReports(List<Call> calls) {
        return matching(RuleFixtures.partnerAndAcquaintances(calls), "C-CLOSENESS", "partner");
    }

    /** B-13: the partner is among the three most called numbers, not the four. */
    @Test
    void aPartnerWhoIsFourthIsReported() {
        List<Call> fourth = new ArrayList<>(calls(1, 5));
        fourth.addAll(calls(2, 4));
        fourth.addAll(calls(3, 3));
        fourth.addAll(calls(0, 2));
        assertEquals(1, partnerReports(fourth));
        List<Call> third = new ArrayList<>(calls(1, 5));
        third.addAll(calls(2, 4));
        third.addAll(calls(0, 2));
        third.addAll(calls(3, 1));
        assertEquals(0, partnerReports(third));
    }

    /** B-19: a hidden number is stored as nothing; all hidden calls together are no number that outranks the partner. */
    @Test
    void hiddenCallsTakeNoPlaceAmongTheMostCalled() {
        List<Call> calls = new ArrayList<>(calls(1, 5));
        calls.addAll(calls(2, 4));
        calls.addAll(calls(0, 2));
        for (int k = 0; k < 9; k++) {
            calls.add(new Call("", ago(20 + k, 0), 30, CallType.INCOMING, Call.Presentation.RESTRICTED, Origin.event("planted")));
        }
        assertEquals(0, partnerReports(calls));
    }

    // ---- B-ADDRESS ----------------------------------------------------------------------------------------

    private static ContentPlan search(String inAddress, String inTitle) {
        SiteData sites = SiteData.load("NL");
        SiteData.Site engine = sites.ofKind(SiteData.Kind.SEARCH).stream().filter(s -> s.search().isPresent()).findFirst().orElseThrow();
        SiteData.Form form = engine.search().orElseThrow();
        Visit visit = new Visit(engine.domain(), engine.url(form, URLEncoder.encode(inAddress, StandardCharsets.UTF_8)),
                form.title().replace("{q}", inTitle), ago(2, 0), Visit.Transition.GENERATED, 10, Set.of(), SELF);
        return with(bare(), new BrowserPlan(List.of(visit), List.of(), List.of(), List.of()));
    }

    /** B-20 */
    @Test
    void aSearchWithAmpersandAndHashIsAForm() {
        assertEquals(List.of(), reported(search("fish & chips #1", "fish & chips #1"), "B-ADDRESS"));
    }

    /** B-20 */
    @Test
    void aSearchWhoseTitleNamesOtherWordsIsReported() {
        assertEquals(1, reported(search("cheap flights", "garden chairs"), "B-ADDRESS").size());
    }

    // ---- the drawn names ----------------------------------------------------------------------------------

    /** B-21: only the sibling of the answer is exempt, not a friend who happens to bear the same name. */
    @Test
    void aFriendWithTheNameOfAnAnsweredSiblingIsJudged() {
        String given = NameData.load("NL").given(Gender.MALE, 1990, Seed.of(5, 5).stream("fixture.review"));
        Persona answered = persona(b -> b.siblings(List.of(new SiblingAnswer(30, Gender.MALE, given))));
        World b = bare().world();
        WorldPerson friend = RuleFixtures.person("p1", Relation.FRIEND, given, "Example", Gender.FEMALE, "x");
        WorldPerson sibling = RuleFixtures.person("p2", Relation.SIBLING, given, "Example", Gender.FEMALE, "y");
        ContentPlan p = with(bare(answered), new World(b.self(), List.of(friend, sibling), b.pets(), b.places(), b.choices(), b.habits()));
        List<String> found = reported(p, "N-GENDER");
        assertEquals(1, found.size(), "" + found);
    }

    // ---- the six rules that no mutation failed (B-13) -----------------------------------------------------

    private static ContentPlan mailAged(int days) {
        return with(bare(), new MailPlan(List.of(RuleFixtures.mail("Shop", "s", "b", ago(days, 0), SELF)), Optional.empty()));
    }

    @Test
    void aMailboxWithNothingInThirtyDaysIsStale() {
        assertEquals(1, reported(mailAged(31), "E-STALE").size());
        assertEquals(0, reported(mailAged(29), "E-STALE").size());
    }

    @Test
    void twoPeopleSavedUnderOneLabelAreReported() {
        World b = bare().world();
        WorldPerson one = RuleFixtures.person("p1", Relation.FRIEND, "Alex", "Example", Gender.FEMALE, "Alex Example");
        WorldPerson two = RuleFixtures.person("p2", Relation.FRIEND, "Alex", "Example", Gender.FEMALE, "Alex Example");
        ContentPlan p = with(bare(), new World(b.self(), List.of(one, two), b.pets(), b.places(), b.choices(), b.habits()));
        assertEquals(1, matching(p, "N-LABEL", "two people are saved as"));
    }

    private static MediaItem tagged(double lat, double lon, Instant taken) {
        return RuleFixtures.photo(lat, lon, taken);
    }

    @Test
    void thePhotosNearAWorkPlaceThatShouldNotBeAreCounted() {
        ContentPlan retired = bare(persona(x -> x.job(JobKind.RETIRED)));
        WorldPlace work = retired.world().places().stream().filter(x -> x.kind() == PlaceKind.WORK).findFirst().orElseThrow();
        ContentPlan near = with(retired, new MediaPlan(List.of(tagged(work.lat() + 0.0018, work.lon(), ago(9, 0))), List.of()));
        assertEquals(1, matching(near, "O-PRESUMES", ", 1 photos tagged there"));
        ContentPlan far = with(retired, new MediaPlan(List.of(tagged(work.lat() + 0.0027, work.lon(), ago(9, 0))), List.of()));
        assertEquals(0, matching(far, "O-PRESUMES", ", 1 photos tagged there"));
    }

    private static ContentPlan parcel(int daysBefore) {
        Instant at = ago(5, 0);
        Event order = RuleFixtures.caused("order", EventKind.ORDER, at.minus(Duration.ofDays(8)), RuleFixtures.sender(SenderKind.SHOP),
                SELF, Trace.MAIL);
        Event delivery = RuleFixtures.caused("delivery", EventKind.DELIVERY, at.minus(Duration.ofDays(daysBefore)),
                RuleFixtures.sender(SenderKind.PARCEL), Origin.event("order"), Trace.PARCEL_SMS);
        return RuleFixtures.serviceText(SenderKind.PARCEL, "x", at, order, delivery);
    }

    @Test
    void aParcelTextTooLongAfterItsDeliveryIsReported() {
        assertEquals(1, matching(parcel(3), "S-CAUSE", "parcel texts without a delivery"));
        assertEquals(0, matching(parcel(1), "S-CAUSE", "parcel texts without a delivery"));
    }

    private static ContentPlan photoWhileAway(double north) {
        ContentPlan b = bare();
        WorldPlace home = RuleFixtures.home(b);
        return with(b, RuleFixtures.trip(), new MediaPlan(List.of(tagged(home.lat() + north, home.lon(), ago(20, 0))), List.of()));
    }

    @Test
    void aPhotoAtHomeWhileAwayIsReported() {
        assertEquals(1, matching(photoWhileAway(0.0045), "T-AWAY", "taken at home"));
        assertEquals(0, matching(photoWhileAway(0.0135), "T-AWAY", "taken at home"));
    }

    // ---- the six gaps (B-24) ------------------------------------------------------------------------------

    private static ContentPlan calendar(CalEvent e) {
        return with(bare(), new CalendarPlan(List.of(e), List.of(), List.of()));
    }

    @Test
    void rawPoolTextInAnyShownFieldIsReported() {
        Instant at = ago(3, 0);
        CalEvent described = new CalEvent("x", at, at.plusSeconds(3600), false, "", "see [photo]", List.of(), "", null, Set.of(), SELF);
        CalEvent placed = new CalEvent("x", at, at.plusSeconds(3600), false, "{PLACE}", "", List.of(), "", null, Set.of(), SELF);
        assertEquals(1, reported(calendar(described), "M-RAW").size(), "description");
        assertEquals(1, reported(calendar(placed), "M-RAW").size(), "place");
        Alarm alarm = new Alarm(java.time.LocalTime.NOON, Set.of(), true, "wake {CHILD}", Set.of(), SELF);
        assertEquals(1, reported(with(bare(), new CalendarPlan(List.of(), List.of(alarm), List.of())), "M-RAW").size(), "alarm");
        Contact noted = new Contact("c1", "Sam", List.of(), List.of(), null, null, "[link]", false, null, null, null, at, at, SELF);
        assertEquals(1, reported(with(bare(), people(List.of(noted), List.of(), List.of())), "M-RAW").size(), "contact note");
        Visit visit = new Visit("nu.nl", "https://www.nu.nl/", "{q}", at, Visit.Transition.TYPED, 10, Set.of(), SELF);
        assertEquals(1, reported(with(bare(), new BrowserPlan(List.of(visit), List.of(), List.of(), List.of())), "M-RAW").size(), "title");
        assertEquals(1, reported(with(bare(), new NetworkPlan(List.of(), List.of(new BluetoothPair("{NAME_A}", "00:1A:7D:33:44:55",
                1048, at, SELF)))), "M-RAW").size(), "bluetooth");
    }

    @Test
    void everyInstantOfAViewAfterNowIsReported() {
        Instant late = NOW.plus(Duration.ofHours(1));
        Instant past = NOW.minus(Duration.ofSeconds(30));
        SmsMessage sentLate = new SmsMessage(past, late, false, "x", true, null, SmsMessage.MessageStatus.SENT, null, SELF);
        assertEquals(1, reported(with(bare(), people(List.of(), List.of(),
                List.of(RuleFixtures.smsThread(number(1), null, List.of(sentLate), List.of())))), "R-FUTURE").size(), "SMS sent");
        assertEquals(1, reported(with(bare(), new CalendarPlan(List.of(), List.of(), List.of(new Note("x", past, late, true, Set.of(), SELF)))),
                "R-FUTURE").size(), "note edited");
        assertEquals(1, reported(with(bare(), new NetworkPlan(List.of(new WifiNetwork("n", "home", WifiNetwork.Security.OPEN, false,
                past, late, SELF)), List.of())), "R-FUTURE").size(), "last connected");
        assertEquals(1, reported(with(bare(), new BrowserPlan(List.of(), List.of(new Cookie("nu.nl", "id", late, late.plusSeconds(60), SELF)),
                List.of(), List.of())), "R-FUTURE").size(), "cookie");
        ContentPlan b = bare();
        ContentPlan vault = new ContentPlan(b.persona(), b.world(), b.chronicle(), b.people(), b.calendar(), b.travel(), b.device(),
                b.network(), b.usage(), b.apps(), b.browser(), new VaultPlan(List.of(new VaultEntry("nu.nl", "u", "p", late, SELF))),
                b.traces(), b.media(), b.mail(), b.styles(), b.conversations(), b.reserve(), b.warnings(), b.dataVersions(),
                b.simNumber(), b.facts());
        assertEquals(1, reported(vault, "R-FUTURE").size(), "vault");
        assertEquals(1, reported(with(bare(), people(List.of(), List.of(RuleFixtures.call(number(1), past, 60, CallType.OUTGOING)), List.of())),
                "R-FUTURE").size(), "end of a call");
        assertEquals(1, reported(with(bare(), new People(List.of(), List.of(), List.of(),
                List.of(new Voicemail(number(1), past, 60, SELF)), List.of())), "R-FUTURE").size(), "end of a voicemail");
        assertEquals(1, reported(with(bare(), new BrowserPlan(List.of(new Visit("nu.nl", "https://www.nu.nl/", "x", past,
                Visit.Transition.TYPED, 60, Set.of(), SELF)), List.of(), List.of(), List.of())), "R-FUTURE").size(), "end of a visit");
        assertEquals(1, reported(with(bare(), new UsagePlan(List.of(stay(SystemApps.DIALER, past, 60, SELF)), Map.of())), "R-FUTURE").size(),
                "end of a stay");
    }

    @Test
    void whatIsWrittenOrSavedInASleepIsReported() {
        Event night = RuleFixtures.event("night", EventKind.SLEEP, ago(3, 0), ago(3, -8));
        Instant in = ago(3, -4);
        ContentPlan asleep = with(bare(), chronicle(night));
        assertEquals(1, reported(with(asleep, new CalendarPlan(List.of(), List.of(), List.of(new Note("x", in, ago(2, 0), true, Set.of(), SELF)))),
                "T-ASLEEP").size(), "note created");
        assertEquals(1, reported(with(asleep, new CalendarPlan(List.of(), List.of(), List.of(new Note("x", ago(4, 0), in, true, Set.of(), SELF)))),
                "T-ASLEEP").size(), "note edited");
        ContentPlan b = asleep;
        ContentPlan vault = new ContentPlan(b.persona(), b.world(), b.chronicle(), b.people(), b.calendar(), b.travel(), b.device(),
                b.network(), b.usage(), b.apps(), b.browser(), new VaultPlan(List.of(new VaultEntry("nu.nl", "u", "p", in, SELF))),
                b.traces(), b.media(), b.mail(), b.styles(), b.conversations(), b.reserve(), b.warnings(), b.dataVersions(),
                b.simNumber(), b.facts());
        assertEquals(1, reported(vault, "T-ASLEEP").size(), "vault");
        for (MediaKind kind : List.of(MediaKind.SCREENSHOT, MediaKind.DOWNLOAD, MediaKind.SAVED)) {
            MediaItem item = new MediaItem(kind, "f", in, ago(2, 0), "s", null, 0, 0, false, null, null, null, Set.of(), "", null, SELF);
            assertEquals(1, reported(with(asleep, new MediaPlan(List.of(item), List.of())), "T-ASLEEP").size(), kind.name());
        }
    }

    @Test
    void aBlockedNumberIsJudged() {
        assertEquals(1, reported(with(bare(), new People(List.of(), List.of(), List.of(), List.of(), List.of("+318001234"))),
                "N-NUMBER").size());
    }

    @Test
    void aBirthdayOfALabelThatIsPartOfAnotherNameIsNoBirthday() {
        Contact sam = contact("c1", "Sam", number(1), LocalDate.of(1990, 3, 14));
        CalEvent other = RuleFixtures.event("Samantha", Instant.parse("1990-03-14T00:00:00Z"), true);
        assertEquals(2, reported(with(bare(), people(List.of(sam), List.of(), List.of()),
                new CalendarPlan(List.of(other), List.of(), List.of())), "R-BIRTHDAY").size());
    }

    @Test
    void aSenderIdIsExplainedByTheNameOfItsCompany() {
        CountryPack pack = Checks.packOf(bare().persona());
        Sender sender = java.util.Arrays.stream(SenderKind.values()).flatMap(k -> pack.senders(k).stream())
                .filter(s -> !s.id().isEmpty() && !s.id().equalsIgnoreCase(s.name())).findFirst().orElseThrow();
        List<SmsMessage> texts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            // with a code: an operator's text without one is its welcome abroad, which needs no cause on the phone
            texts.add(RuleFixtures.sms(ago(3 + i, 0), true, "x 123456", null));
        }
        People people = new People(List.of(), List.of(),
                List.of(RuleFixtures.smsThread(sender.id(), sender.kind(), texts, List.of())), List.of(), List.of());
        String site = sender.name().toLowerCase(Locale.ROOT).replace(" ", "") + ".nl";
        BrowserPlan seen = new BrowserPlan(List.of(RuleFixtures.visit(site, "https://" + site + "/", ago(4, 0))), List.of(), List.of(), List.of());
        assertEquals(0, reported(with(bare(), people, seen), "G-TIDY").size());
        assertEquals(1, reported(with(bare(), people), "G-TIDY").size());
    }
}
