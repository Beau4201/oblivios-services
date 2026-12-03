// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.oblivios.decoy.content.check.RuleFixtures.ago;
import static org.oblivios.decoy.content.check.RuleFixtures.bare;
import static org.oblivios.decoy.content.check.RuleFixtures.contact;
import static org.oblivios.decoy.content.check.RuleFixtures.number;
import static org.oblivios.decoy.content.check.RuleFixtures.people;
import static org.oblivios.decoy.content.check.RuleFixtures.persona;
import static org.oblivios.decoy.content.check.RuleFixtures.planted;
import static org.oblivios.decoy.content.check.RuleFixtures.trip;
import static org.oblivios.decoy.content.check.RuleFixtures.with;

import static org.oblivios.decoy.content.check.RuleFixtures.chronicle;
import static org.oblivios.decoy.content.check.RuleFixtures.event;
import static org.oblivios.decoy.content.check.RuleFixtures.caused;
import static org.oblivios.decoy.content.check.RuleFixtures.sender;
import static org.oblivios.decoy.content.check.RuleFixtures.serviceText;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.check.rules.GOrigin;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.surface.MailMessage;
import org.oblivios.decoy.content.surface.MailPlan;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;
import org.oblivios.decoy.content.persona.PersonaProfile.JobKind;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.CalendarPlan;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.CallType;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.Relation;
import static org.oblivios.decoy.content.check.RuleFixtures.ZONE;
import java.util.Map;
import java.util.Set;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;
import org.oblivios.decoy.content.surface.MediaPlan;
import org.oblivios.decoy.content.surface.TravelPlan;
import org.oblivios.decoy.content.surface.SystemApps;
import org.oblivios.decoy.content.surface.UsagePlan;
import org.oblivios.decoy.content.surface.UsageSession;

class OriginRulesTest {
    /** A test item that names an origin; no story of today holds one. */
    private record Stated(Origin origin) implements Sourced {}

    private static int count(ContentPlan p, String id) {
        return planted(p).only(id).size();
    }

    /** A night from {@code from} to {@code to} and one outgoing call of the persona at {@code call}. */
    private static ContentPlan night(String from, String to, String call) {
        return with(bare(), chronicle(event("night", EventKind.SLEEP, Instant.parse(from), Instant.parse(to))),
                people(List.of(), List.of(RuleFixtures.call(number(1), Instant.parse(call), 60, CallType.OUTGOING)), List.of()));
    }

    @Test
    void callWhileAsleepIsReported() {
        assertEquals(1, count(night("2026-11-20T22:00:00Z", "2026-11-21T06:00:00Z", "2026-11-21T02:00:00Z"), "T-ASLEEP"));
    }

    @Test
    void callAtTheEdgeOfSleepPasses() {
        assertEquals(0, count(night("2026-11-20T22:00:00Z", "2026-11-21T06:00:00Z", "2026-11-20T22:10:00Z"), "T-ASLEEP"));
        assertEquals(0, count(night("2026-11-20T22:00:00Z", "2026-11-21T06:00:00Z", "2026-11-21T07:00:00Z"), "T-ASLEEP"));
    }

    /** A call that rings in the night wakes the persona: answering it and the dialer's stay are no fault; others stay one. */
    @Test
    void anAnsweredNightCallPasses() {
        Instant at = Instant.parse("2026-11-21T02:00:00Z");
        for (boolean night : new boolean[] {true, false}) {
            Event ring = new Event("ring", EventKind.CALL, at, at, ZONE, "", List.of(), Event.Layer.SMALL, Set.of(),
                    night ? Map.of("night", "true") : Map.of(), Origin.answer("JOB"));
            Call call = new Call(number(1), at, 60, CallType.INCOMING, Call.Presentation.ALLOWED, Origin.event("ring"));
            UsageSession stay = new UsageSession(at.plusSeconds(1), 60, SystemApps.DIALER, Origin.event("ring"));
            ContentPlan p = with(bare(), chronicle(event("night", EventKind.SLEEP, Instant.parse("2026-11-20T22:00:00Z"),
                    Instant.parse("2026-11-21T06:00:00Z")), ring), people(List.of(), List.of(call), List.of()),
                    new UsagePlan(List.of(stay), Map.of()));
            assertEquals(night ? 0 : 2, count(p, "T-ASLEEP"), "night " + night);
        }
    }

    /** Two sleeps at home that overlap (a night worker's day sleep and the night's) are one person asleep twice. */
    @Test
    void twoSleepsThatOverlapAreReported() {
        ContentPlan overlapping = with(bare(), chronicle(
                event("day", EventKind.SLEEP, Instant.parse("2026-11-20T13:34:00Z"), Instant.parse("2026-11-20T21:04:00Z")),
                event("night", EventKind.SLEEP, Instant.parse("2026-11-20T19:21:00Z"), Instant.parse("2026-11-21T02:51:00Z"))));
        assertEquals(1, count(overlapping, "T-OVERLAP"));
        ContentPlan apart = with(bare(), chronicle(
                event("day", EventKind.SLEEP, Instant.parse("2026-11-20T13:34:00Z"), Instant.parse("2026-11-20T19:04:00Z")),
                event("night", EventKind.SLEEP, Instant.parse("2026-11-20T21:21:00Z"), Instant.parse("2026-11-21T02:51:00Z"))));
        assertEquals(0, count(apart, "T-OVERLAP"));
    }

    /** An office persona, Monday to Friday, whose chronicle holds one event of {@code kind} on {@code day}. */
    private static ContentPlan dayWith(EventKind kind, String day) {
        return with(bare(persona(b -> b.job(JobKind.OFFICE))), chronicle(event("e", kind, Instant.parse(day + "T07:00:00Z"),
                Instant.parse(day + "T15:00:00Z"))));
    }

    @Test
    void workOnAPublicHolidayIsReported() {
        assertEquals(1, count(dayWith(EventKind.WORK, "2026-04-27"), "T-DAY-KIND"));
        assertEquals(0, count(dayWith(EventKind.WORK, "2026-04-28"), "T-DAY-KIND"));
    }

    @Test
    void workOnADayWithoutWorkIsReported() {
        assertEquals(1, count(dayWith(EventKind.WORK, "2026-11-21"), "T-DAY-KIND"));
    }

    @Test
    void schoolInTheSummerHolidayIsReported() {
        assertEquals(1, count(dayWith(EventKind.BRING_CHILD, "2026-07-27"), "T-DAY-KIND"));
        assertEquals(0, count(dayWith(EventKind.BRING_CHILD, "2026-11-24"), "T-DAY-KIND"));
    }

    @Test
    void workOnALeaveDayIsReported() {
        Instant start = Instant.parse("2026-11-24T07:00:00Z");
        Instant end = Instant.parse("2026-11-24T15:00:00Z");
        assertEquals(1, count(with(bare(persona(b -> b.job(JobKind.OFFICE))),
                chronicle(event("work", EventKind.WORK, start, end), event("leave", EventKind.LEAVE, start, end))), "T-DAY-KIND"));
    }

    @Test
    void aParcelTextWithoutADeliveryIsReported() {
        Instant at = ago(3, 0);
        String carrier = sender(SenderKind.PARCEL);
        assertEquals(1, count(serviceText(SenderKind.PARCEL, "x", at), "S-CAUSE"));
        Event order = caused("order", EventKind.ORDER, at.minus(Duration.ofDays(3)), sender(SenderKind.SHOP),
                Origin.world("self"), Trace.MAIL);
        Event delivery = caused("delivery", EventKind.DELIVERY, at.plus(Duration.ofHours(4)), carrier, Origin.event("order"),
                Trace.PARCEL_SMS);
        assertEquals(0, count(serviceText(SenderKind.PARCEL, "x", at, order, delivery), "S-CAUSE"));
    }

    @Test
    void aCodeWithoutALogInIsReported() {
        Instant at = ago(3, 0);
        assertEquals(1, count(serviceText(SenderKind.BANK, "x 123456 y", at), "S-CAUSE"));
        assertEquals(0, count(serviceText(SenderKind.BANK, "x y", at), "S-CAUSE"));
        Event login = caused("login", EventKind.LOGIN, at.minusSeconds(60), sender(SenderKind.BANK), Origin.world("self"),
                Trace.CODE_SMS);
        assertEquals(0, count(serviceText(SenderKind.BANK, "x 123456 y", at, login), "S-CAUSE"));
    }

    @Test
    void aReceiptWithoutAPurchaseIsReported() {
        Instant at = ago(3, 0);
        String shop = sender(SenderKind.SHOP);
        MailPlan mail = new MailPlan(List.of(RuleFixtures.mail(shop, "s", "b", at, Origin.world("self"))), Optional.empty());
        assertEquals(1, count(with(bare(), chronicle(), mail), "S-CAUSE"));
        Event order = caused("order", EventKind.ORDER, at.minusSeconds(90), shop, Origin.world("self"), Trace.MAIL);
        assertEquals(0, count(with(bare(), chronicle(order), mail), "S-CAUSE"));
    }

    /** The story itself is judged too: a trace that only another kind of event, or its cause, can leave. */
    @Test
    void aTraceWithoutItsCauseIsReported() {
        Origin self = Origin.world("self");
        for (Event wrong : List.of(caused("a", EventKind.PAYMENT, ago(3, 0), "x", self, Trace.PARCEL_SMS),
                caused("b", EventKind.DELIVERY, ago(3, 0), "x", self, Trace.PARCEL_SMS),
                caused("c", EventKind.ORDER, ago(3, 0), "x", self, Trace.CODE_SMS),
                caused("d", EventKind.PAYMENT, ago(3, 0), "x", self, Trace.PAYMENT_SMS))) {
            assertEquals(1, count(with(bare(), chronicle(wrong)), "S-CAUSE"), wrong.toString());
        }
    }

    /** A booking is a purchase: a payment that follows it, as a share of a booked hotel, has its cause. */
    @Test
    void aPaymentOfABookingHasItsPurchase() {
        Event booking = caused("bk", EventKind.BOOKING, ago(4, 0), "x", Origin.world("self"));
        Event paid = caused("p", EventKind.PAYMENT, ago(3, 0), "x", Origin.event("bk"), Trace.PAYMENT_SMS);
        assertEquals(0, count(with(bare(), chronicle(booking, paid)), "S-CAUSE"));
    }

    /** A transfer between people (a loan, a split bill) is asked for in its conversation, and has no purchase to name. */
    @Test
    void aTransferAskedForInAConversationNeedsNoPurchase() {
        Event story = caused("t", EventKind.PAYMENT, ago(3, 0), "x", Origin.world("p1"), Trace.PAYMENT_SMS);
        Event asked = new Event(story.id(), story.kind(), story.start(), story.end(), story.zone(), story.placeId(), story.people(),
                Event.Layer.CONVERSATION, story.traces(), story.details(), story.origin());
        assertEquals(0, count(with(bare(), chronicle(asked)), "S-CAUSE"));
        assertEquals(1, count(with(bare(), chronicle(story)), "S-CAUSE"), "a payment of the story with no purchase is still reported");
    }

    @Test
    void itemWithoutOriginIsReported() {
        ContentPlan p = with(bare(), people(List.of(contact("c1", "Sam Example", number(1))), List.of(), List.of()));
        List<Violation> found = planted(p).only("G-ORIGIN");
        assertTrue(found.stream().anyMatch(v -> v.detail().contains("Contact")), "found " + found);
    }

    /** A number that is no contact is in the log only with an event that caused it. */
    @Test
    void aStrangersNumberNeedsAnEvent() {
        Event spam = caused("spam", EventKind.CALL, ago(3, 0), "", Origin.world("self"), Trace.CALL);
        Call caused = new Call("+31699999999", ago(3, 0), 0, CallType.MISSED, Call.Presentation.ALLOWED, Origin.event("spam"));
        assertEquals(0, count(with(bare(), chronicle(spam), people(List.of(), List.of(caused), List.of())), "R-CALL-CONTACT"));
        Call uncaused = new Call("+31699999999", ago(3, 0), 0, CallType.MISSED, Call.Presentation.ALLOWED, Origin.world("self"));
        assertEquals(1, count(with(bare(), chronicle(spam), people(List.of(), List.of(uncaused), List.of())), "R-CALL-CONTACT"));
    }

    @Test
    void unresolvedOriginIsReported() {
        Origin nowhere = Origin.world("person.nobody");
        List<Violation> out = new ArrayList<>();
        GOrigin.judge(List.of(new Stated(nowhere)), PlanStory.of(bare()), out);
        assertEquals(1, out.size());
        assertEquals(List.of(nowhere), out.get(0).facts());
    }

    @Test
    void acquaintancesCalledMostIsReported() {
        List<Call> toAcquaintance = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            toAcquaintance.add(RuleFixtures.call(number(12), ago(1 + i, i), 60, CallType.INCOMING));
        }
        List<Violation> found = planted(RuleFixtures.partnerAndAcquaintances(toAcquaintance)).only("C-CLOSENESS");
        assertTrue(found.stream().anyMatch(v -> v.detail().contains("acquaintances")), "found " + found);
        assertTrue(found.stream().anyMatch(v -> v.detail().contains("partner")), "found " + found);
        // each of the ten closest called this month, the partner most: no closeness violation
        List<Call> close = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            for (int k = 0; k <= (i == 0 ? 5 : 1); k++) {
                close.add(RuleFixtures.call(number(i), ago(1 + k, i), 60, CallType.OUTGOING));
            }
        }
        close.add(RuleFixtures.call(number(12), ago(3, 1), 60, CallType.INCOMING));
        assertEquals(0, count(RuleFixtures.partnerAndAcquaintances(close), "C-CLOSENESS"));
    }

    @Test
    void appointmentDuringATripIsReported() {
        CalendarPlan during = new CalendarPlan(List.of(RuleFixtures.event("Meeting", ago(20, 0), false)), List.of(), List.of());
        assertEquals(1, count(with(bare(), trip(), during), "T-AWAY"));
        CalendarPlan after = new CalendarPlan(List.of(RuleFixtures.event("Meeting", ago(10, 0), false)), List.of(), List.of());
        assertEquals(0, count(with(bare(), trip(), after), "T-AWAY"));
    }

    /** A public holiday is an all-day entry that is not yearly: a phone's calendar shows it while its owner is away. */
    @Test
    void anAllDayEntryDuringATripIsNoAppointment() {
        Instant at = ago(20, 0);
        CalEvent holiday = new CalEvent("Holiday", at, at.plus(Duration.ofDays(1)), true, "", "", List.of(), "", null, Set.of(),
                Origin.world("self"));
        assertEquals(0, count(with(bare(), trip(), new CalendarPlan(List.of(holiday), List.of(), List.of())), "T-AWAY"));
    }

    @Test
    void onlineShopAsAPlaceIsReported() {
        String online = Checks.packOf(bare().persona()).onlineShops().get(0);
        TravelPlan shop = RuleFixtures.shopTrip(online);
        TravelPlan market = RuleFixtures.shopTrip("Market Example");
        // the shops of today's timeline are drawn from the pack's senders, so the base may hold an online one already
        int before = count(bare(), "S-PHYSICAL");
        assertEquals(before + 1, count(with(bare(), shop), "S-PHYSICAL"));
        assertEquals(before, count(with(bare(), market), "S-PHYSICAL"));
    }

    @Test
    void workPlaceWithoutAJobIsReported() {
        assertEquals(1, count(bare(persona(b -> b.job(JobKind.RETIRED))), "O-PRESUMES"));
        assertEquals(0, count(bare(persona(b -> b.job(JobKind.OFFICE))), "O-PRESUMES"));
    }

    @Test
    void exposureDisagreeingWithTheSunIsReported() {
        org.oblivios.decoy.content.surface.Exposure bright = new org.oblivios.decoy.content.surface.Exposure(1.0 / 500, 100, 6.9);
        org.oblivios.decoy.content.surface.Exposure dark = new org.oblivios.decoy.content.surface.Exposure(1.0 / 4, 800, 6.9);
        org.oblivios.decoy.content.surface.Exposure dim = new org.oblivios.decoy.content.surface.Exposure(1.0 / 60, 400, 6.9);
        Instant juneNoon = Instant.parse("2026-06-21T11:40:00Z");
        Instant juneMidnight = Instant.parse("2026-06-21T23:40:00Z");
        String homeId = bare().world().places().stream()
                .filter(p -> p.kind() == org.oblivios.decoy.content.story.PlaceKind.HOME).findFirst().orElseThrow().id();
        Event noonEvent = new Event("ev-noon", EventKind.ACTIVITY, juneNoon.minusSeconds(60), juneNoon.plusSeconds(60),
                ZONE, homeId, List.of(), Event.Layer.ROUTINE, Set.of(), Map.of(), Origin.answer("ACTIVITIES"));
        Event nightEvent = new Event("ev-night", EventKind.ACTIVITY, juneMidnight.minusSeconds(60), juneMidnight.plusSeconds(60),
                ZONE, homeId, List.of(), Event.Layer.ROUTINE, Set.of(), Map.of(), Origin.answer("ACTIVITIES"));
        Chronicle c = chronicle(noonEvent, nightEvent);

        // No GPS: M-EXIF reads the place from the event named by origin
        MediaItem brightAtNight = new MediaItem(MediaKind.CAMERA_CHOSEN, "PXL_1.jpg", juneMidnight, juneMidnight.plusSeconds(1),
                "/sdcard/a.jpg", null, 0, 0, true, null, null, null, Set.of("gps"), "", bright, Origin.event("ev-night"));
        MediaItem darkAtNoon = new MediaItem(MediaKind.CAMERA_CHOSEN, "PXL_2.jpg", juneNoon, juneNoon.plusSeconds(1),
                "/sdcard/b.jpg", null, 0, 0, true, null, null, null, Set.of("gps"), "", dark, Origin.event("ev-noon"));
        MediaItem brightAtNoon = new MediaItem(MediaKind.CAMERA_CHOSEN, "PXL_3.jpg", juneNoon, juneNoon.plusSeconds(1),
                "/sdcard/c.jpg", null, 0, 0, true, null, null, null, Set.of("gps"), "", bright, Origin.event("ev-noon"));
        MediaItem darkAtNight = new MediaItem(MediaKind.CAMERA_CHOSEN, "PXL_4.jpg", juneMidnight, juneMidnight.plusSeconds(1),
                "/sdcard/d.jpg", null, 0, 0, true, null, null, null, Set.of("gps"), "", dark, Origin.event("ev-night"));
        MediaItem dimAtNoon = new MediaItem(MediaKind.CAMERA_CHOSEN, "PXL_5.jpg", juneNoon, juneNoon.plusSeconds(1),
                "/sdcard/e.jpg", null, 0, 0, true, null, null, null, Set.of("gps"), "", dim, Origin.event("ev-noon"));

        assertEquals(1, count(with(bare(), c, new MediaPlan(List.of(brightAtNight), List.of())), "M-EXIF"));
        assertEquals(1, count(with(bare(), c, new MediaPlan(List.of(darkAtNoon), List.of())), "M-EXIF"));
        assertEquals(0, count(with(bare(), c, new MediaPlan(List.of(brightAtNoon, darkAtNight, dimAtNoon), List.of())), "M-EXIF"));
    }

    /** No GPS and an event that holds no place: the sun at a guessed place would misreport, so nothing is judged. */
    @Test
    void exposureWithoutAnyKnownPlaceIsNotJudged() {
        org.oblivios.decoy.content.surface.Exposure bright = new org.oblivios.decoy.content.surface.Exposure(1.0 / 500, 100, 6.9);
        Instant juneMidnight = Instant.parse("2026-06-21T23:40:00Z");
        Event placeless = new Event("ev-nowhere", EventKind.ACTIVITY, juneMidnight.minusSeconds(60), juneMidnight.plusSeconds(60),
                ZONE, "", List.of(), Event.Layer.ROUTINE, Set.of(), Map.of(), Origin.answer("ACTIVITIES"));
        MediaItem brightAtNightNoPlace = new MediaItem(MediaKind.CAMERA_CHOSEN, "PXL_6.jpg", juneMidnight, juneMidnight.plusSeconds(1),
                "/sdcard/f.jpg", null, 0, 0, true, null, null, null, Set.of("gps"), "", bright, Origin.event("ev-nowhere"));
        MediaItem brightAtNightWorldOrigin = new MediaItem(MediaKind.CAMERA_CHOSEN, "PXL_7.jpg", juneMidnight, juneMidnight.plusSeconds(1),
                "/sdcard/g.jpg", null, 0, 0, true, null, null, null, Set.of("gps"), "", bright, Origin.world("self"));
        assertEquals(0, count(with(bare(), chronicle(placeless),
                new MediaPlan(List.of(brightAtNightNoPlace, brightAtNightWorldOrigin), List.of())), "M-EXIF"));
    }
}
