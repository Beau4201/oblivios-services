// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.oblivios.decoy.content.check.RuleFixtures.ago;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.check.RuleFixtures;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.data.NetworkData;
import org.oblivios.decoy.content.data.PhoneNumbers;
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile.TravelMode;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.world.WorldPlace;

/** The findings of the whole-branch review of 2026-12-03 that are about a view, one test for each. */
class ReviewSurfaceFindingsTest {
    private static final Origin SELF = Origin.world("self");

    private static Instant now() {
        return RuleFixtures.base().chronicle().now();
    }

    private static boolean deepIn(Instant at, Event sleep) {
        return at.isAfter(sleep.start().plus(Availability.SLEEP_EDGE)) && at.isBefore(sleep.end().minus(Availability.SLEEP_EDGE));
    }

    private static List<SmsThread> sent(Instant at) {
        return List.of(RuleFixtures.smsThread(RuleFixtures.number(1), null, List.of(RuleFixtures.sms(at, false, "x", null)),
                List.of()));
    }

    private static MediaItem photoOf(String event, Instant at) {
        return new MediaItem(MediaKind.CAMERA_CHOSEN, "PXL_r.jpg", at, at.plusSeconds(2), "/sdcard/r.jpg", null, 0, 0, true, null,
                null, null, Set.of(), "", null, Origin.event(event));
    }

    // ---- the usage trail ----------------------------------------------------------------------------------

    /** B-01 */
    @Test
    void theMessagingAppOpensBeforeAMessageSent() {
        Instant at = ago(3, 0);
        List<UsageSession> sessions = UsageSurface.generate(RuleFixtures.chronicle(), List.of(), List.of(), List.of(), sent(at),
                List.of()).sessions();
        assertEquals(List.of(SystemApps.MESSAGING), sessions.stream().map(UsageSession::pkg).toList());
        UsageSession s = sessions.get(0);
        assertTrue(s.start().isBefore(at) && !s.start().isBefore(at.minus(UsageSurface.OPENS_LEAD)), s.toString());
        assertTrue(s.start().plusSeconds(s.seconds()).isAfter(at), "the app is in front while the message goes: " + s);
    }

    /** A quick chat is one stay of the messaging app, not a row of stays of a few seconds. */
    @Test
    void aQuickChatIsOneStayOfTheMessagingApp() {
        Instant at = ago(3, 0);
        List<SmsThread> chat = List.of(RuleFixtures.smsThread(RuleFixtures.number(1), null,
                List.of(RuleFixtures.sms(at, false, "x", null), RuleFixtures.sms(at.plusSeconds(11), false, "y", null)), List.of()));
        List<UsageSession> sessions = UsageSurface.generate(RuleFixtures.chronicle(), List.of(), List.of(), List.of(), chat, List.of())
                .sessions();
        assertEquals(1, sessions.size(), sessions.toString());
        UsageSession s = sessions.get(0);
        assertTrue(s.start().plusSeconds(s.seconds()).isAfter(at.plusSeconds(11)), "in front until the last message: " + s);
    }

    /** T3 and T4: no messaging stay for an event, no camera stay for an event of which the gallery holds no photo. */
    @Test
    void anEventAloneOpensNeitherMessagingNorCamera() {
        Event told = RuleFixtures.caused("m", EventKind.ERRAND, ago(3, 0), "x", SELF, Trace.MESSAGE, Trace.MMS);
        Event shot = RuleFixtures.caused("p", EventKind.ERRAND, ago(2, 0), "x", SELF, Trace.PHOTO);
        Chronicle c = RuleFixtures.chronicle(told, shot);
        assertEquals(List.of(), UsageSurface.generate(c, List.of(), List.of(), List.of(), List.of(), List.of()).sessions());
        assertEquals(List.of(SystemApps.CAMERA), UsageSurface.generate(c, List.of(), List.of(), List.of(), List.of(),
                List.of(photoOf("p", ago(2, 0)))).sessions().stream().map(UsageSession::pkg).toList());
    }

    /** B-17: the app opens a moment before the action, but never in a sleep. */
    @Test
    void noStayOpensInASleep() {
        Event night = RuleFixtures.event("night", EventKind.SLEEP, ago(3, 0), ago(3, -8));
        // half a second inside the edge before the end of the sleep, and just inside the edge after its start
        Instant waking = night.end().minus(Availability.SLEEP_EDGE).plusMillis(500);
        Instant dozing = night.start().plus(Availability.SLEEP_EDGE).minusMillis(100);
        List<Call> calls = List.of(RuleFixtures.call(RuleFixtures.number(1), waking, 30, CallType.OUTGOING),
                RuleFixtures.call(RuleFixtures.number(1), dozing, 30, CallType.INCOMING));
        List<Visit> visits = List.of(RuleFixtures.visit("nu.nl", "https://www.nu.nl/", waking.plusMillis(200)));
        List<UsageSession> sessions = UsageSurface.generate(RuleFixtures.chronicle(night), List.of(), calls, visits, sent(waking),
                List.of()).sessions();
        assertEquals(4, sessions.size(), sessions.toString());
        sessions.forEach(s -> assertFalse(deepIn(s.start(), night), "opens in the sleep: " + s));
    }

    /** B-17: nothing the phone logs runs past now. */
    @Test
    void noStayRunsPastNow() {
        Instant late = now().minusSeconds(5);
        List<UsageSession> sessions = UsageSurface.generate(RuleFixtures.chronicle(), List.of(),
                List.of(RuleFixtures.call(RuleFixtures.number(1), late, 5, CallType.OUTGOING)), List.of()).sessions();
        assertEquals(1, sessions.size());
        assertFalse(sessions.get(0).start().plusSeconds(sessions.get(0).seconds()).isAfter(now()), sessions.toString());
        Instant ringing = now().minusMillis(1_500);
        sessions = UsageSurface.generate(RuleFixtures.chronicle(), List.of(),
                List.of(RuleFixtures.call(RuleFixtures.number(1), ringing, 1, CallType.INCOMING)), List.of()).sessions();
        assertFalse(sessions.get(0).start().plusSeconds(sessions.get(0).seconds()).isAfter(now()), sessions.toString());
    }

    /** B-17 */
    @Test
    void noCallRunsPastNow() {
        int logged = 0;
        for (long n = 0; n < 40; n++) {
            Event spam = RuleFixtures.caused("spam" + n, EventKind.CALL, now().minusSeconds(3), "", SELF, Trace.CALL);
            CallLog log = CallLog.of(RuleFixtures.base().world(), RuleFixtures.chronicle(spam), PhoneNumbers.of("NL"),
                    Draws.of(Seed.of(n, 1)));
            for (Call c : log.calls()) {
                logged++;
                assertFalse(c.at().plusSeconds(c.durationSeconds()).isAfter(now()), c.toString());
            }
        }
        assertTrue(logged > 0, "no call was logged");
    }

    /** B-17 */
    @Test
    void theLastPageIsLeftAtNowAtTheLatest() {
        List<Visit> history = new ArrayList<>(List.of(RuleFixtures.visit("nu.nl", "https://www.nu.nl/", now().minusSeconds(4))));
        BrowserSurface.leaveBeforeTheNext(history, now());
        assertEquals(4, history.get(0).seconds());
    }

    // ---- people and networks ------------------------------------------------------------------------------

    /** B-16: a sleep that runs past now is no reason to save a contact in it. */
    @Test
    void noContactIsMadeInASleepThatRunsPastNow() {
        Chronicle base = RuleFixtures.base().chronicle();
        // a phone of twenty hours: no event that takes time is longer than two days
        Instant start = base.now().minus(Duration.ofHours(20));
        Event sleep = RuleFixtures.event("long", EventKind.SLEEP, start.plus(Duration.ofHours(1)), base.now().plus(Duration.ofHours(4)));
        Chronicle night = new Chronicle(List.of(sleep), base.routine(), List.of(), start, base.now(), base.zone());
        People people = PeopleSurface.generate(RuleFixtures.base().world(), night, org.oblivios.decoy.content.check.Checks
                .packOf(RuleFixtures.base().persona()), org.oblivios.decoy.content.TestSetup.device(), Draws.of(Seed.of(4, 4)));
        assertFalse(people.contacts().isEmpty());
        people.contacts().forEach(c -> assertFalse(deepIn(c.created(), sleep), "made in the sleep: " + c));
    }

    /** B-16 */
    @Test
    void aContactMadeThisMomentIsNotChanged() {
        for (long n = 0; n < 200; n++) {
            Instant made = now().minusNanos(1_000);
            assertEquals(made, PeopleSurface.changed(made, RuleFixtures.chronicle(), Spreads.load("NL"),
                    Seed.of(n, 1).stream("review.changed")));
        }
    }

    /** B-16 */
    @Test
    void aContactIsMadeBeforeItsFirstMessage() {
        Contact late = RuleFixtures.contact("c1", "Sam Example", RuleFixtures.number(1));
        Instant first = ago(60, 0);
        FilledConversation talk = new FilledConversation("pool-1", "chat", null, List.of("c1"), Set.of(),
                List.of(RuleFixtures.sms(first, true, "x", null)), true);
        People people = PeopleSurface.withConversations(RuleFixtures.people(List.of(late), List.of(), List.of()), List.of(talk),
                RuleFixtures.chronicle(), Draws.of(Seed.of(1, 1)));
        Contact c = people.contacts().get(0);
        assertTrue(c.created().isBefore(first), c.toString());
        assertFalse(c.changed().isBefore(c.created()), c.toString());
        assertFalse(c.created().isBefore(RuleFixtures.base().chronicle().phoneStart()), c.toString());
    }

    /** B-16: a hotel whose evening is all slept through is not saved, never saved in the sleep. */
    @Test
    void noHotelNetworkIsSavedInASleep() {
        NetworkData data = NetworkData.parse("NL", "# source: test\n# licence: test\n# version: test\n# source: test data\n"
                + "ssid.venue.HOTEL=Hotelnet {name}\nssid.venue.formShare.HOTEL=100\nssid.venue.saved.percent.HOTEL=100\n");
        Instant from = ago(30, 0);
        Instant to = ago(26, 0);
        Origin answered = Origin.answer("TRIPS");
        Trip trip = new Trip("trip-1", List.of(new WorldPlace("trip-1.0", PlaceKind.HOTEL, "Inn", 52.1, 5.1, "", answered)),
                TravelMode.CAR, from, to, RuleFixtures.ZONE, answered);
        Event sleep = RuleFixtures.event("long", EventKind.SLEEP, from.minus(Duration.ofHours(2)), from.plus(Duration.ofDays(2)));
        Chronicle b = RuleFixtures.base().chronicle();
        Chronicle c = new Chronicle(List.of(sleep), b.routine(), List.of(trip), b.phoneStart(), b.now(), b.zone());
        for (long n = 0; n < 5; n++) {
            NetworkSurface.generate(RuleFixtures.base().world(), c, data, Draws.of(Seed.of(n, 1))).wifi().stream()
                    .filter(w -> w.placeId().equals("trip-1.0"))
                    .forEach(w -> assertFalse(deepIn(w.savedAt(), sleep), "saved in the sleep: " + w));
        }
    }

    // ---- the camera ---------------------------------------------------------------------------------------

    /** B-08: two profiles of the same shape are one profile. */
    @Test
    void camerasOfOneShapeAreEqual() {
        int[] table = new int[64];
        java.util.Arrays.fill(table, 9);
        DeviceCameraProfile a = new DeviceCameraProfile(4080, 3072, List.of(table), "PXL_\\d{8}_\\d{9}\\.jpg",
                "'PXL_'yyyyMMdd_HHmmssSSS'.jpg'", true);
        DeviceCameraProfile b = new DeviceCameraProfile(4080, 3072, List.of(table.clone()), "PXL_\\d{8}_\\d{9}\\.jpg",
                "'PXL_'yyyyMMdd_HHmmssSSS'.jpg'", true);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals(a.id(), b.id());
    }

    /** B-26 */
    @Test
    void noValueOfAnExposureIsInfiniteOrNoNumber() {
        assertThrows(IllegalArgumentException.class, () -> new Exposure(Double.NaN, 100, 6.9));
        assertThrows(IllegalArgumentException.class, () -> new Exposure(Double.POSITIVE_INFINITY, 100, 6.9));
        assertThrows(IllegalArgumentException.class, () -> new Exposure(0.01, 100, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new Exposure(0.01, 100, Double.POSITIVE_INFINITY));
    }
}
