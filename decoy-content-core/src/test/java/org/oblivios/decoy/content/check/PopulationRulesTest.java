// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.oblivios.decoy.content.check.RuleFixtures.birthdays;
import static org.oblivios.decoy.content.check.RuleFixtures.planted;
import static org.oblivios.decoy.content.check.RuleFixtures.sites;

import java.util.List;
import org.junit.jupiter.api.Test;

class PopulationRulesTest {
    @Test
    void sameSitesEverywhereAreReported() {
        List<String> one = List.of("a.example", "b.example", "c.example");
        List<Violation> found = planted(List.of(sites(one), sites(one), sites(one))).only("G-SIGNATURE");
        assertTrue(found.stream().anyMatch(v -> v.detail().contains("a.example")), "found " + found);
    }

    @Test
    void differentSitesPass() {
        List<Violation> found = planted(List.of(sites(List.of("a.example", "b.example")), sites(List.of("c.example", "d.example")),
                sites(List.of("e.example", "f.example")))).only("G-SIGNATURE");
        assertEquals(List.of(), found);
    }

    /** Three plans whose only notification has the title {@code title}, on an image that words {@code known} itself. */
    private static List<Violation> notified(String title, String known) {
        org.oblivios.decoy.content.plan.ContentPlan p = RuleFixtures.with(RuleFixtures.bare(), new org.oblivios.decoy.content.surface.TracesPlan(
                List.of(new org.oblivios.decoy.content.surface.NotificationRecord("com.android.messaging", title,
                        java.time.Instant.parse("2026-11-25T10:00:00Z"), org.oblivios.decoy.content.origin.Origin.world("self")))));
        PhoneViews v = PhoneViews.of(p);
        org.oblivios.decoy.content.DeviceFacts f = v.facts();
        PhoneViews held = new PhoneViews(v.people(), v.calendar(), v.media(), v.mail(), v.browser(), v.vault(), v.network(), v.device(),
                v.apps(), v.usage(), v.traces(), v.simNumber(), new org.oblivios.decoy.content.DeviceFacts(f.model(), f.defaultDeviceName(),
                        f.appVersions(), f.ringtones(), f.defaultRingtone(), java.util.Map.of("com.android.messaging", List.of(known)),
                        f.keyboardLayouts(), f.screenWidth(), f.screenHeight()));
        List<Violation> out = new java.util.ArrayList<>();
        new org.oblivios.decoy.content.check.rules.GSignature().check(List.of(held, held, held),
                List.of(p.persona(), p.persona(), p.persona()), out);
        return out;
    }

    private static org.oblivios.decoy.content.plan.ContentPlan titled(String title) {
        return RuleFixtures.with(RuleFixtures.bare(), new org.oblivios.decoy.content.surface.CalendarPlan(List.of(
                RuleFixtures.event(title, java.time.Instant.parse("2026-11-20T10:00:00Z"), false)), List.of(), List.of()));
    }

    @Test
    void calendarTitleAboveItsThresholdIsReported() {
        List<Violation> found = planted(List.of(titled("Same title"), titled("Same title"), titled("Same title"))).only("G-SIGNATURE");
        assertTrue(found.stream().anyMatch(v -> v.detail().startsWith("titles 'Same title' in 3 of 3 plans")), "found " + found);
    }

    private static org.oblivios.decoy.content.plan.ContentPlan allDay(String title, String midnightUtc) {
        return RuleFixtures.with(RuleFixtures.bare(), new org.oblivios.decoy.content.surface.CalendarPlan(List.of(
                RuleFixtures.event(title, java.time.Instant.parse(midnightUtc), true)), List.of(), List.of()));
    }

    /** 2026-04-27 is King's Day: every real phone with the calendar of the country shows its name on that day. */
    @Test
    void aPublicHolidayNameOnItsDayIsNoSignature() {
        // an all-day entry is stored at midnight UTC of its day, as the calendar store keeps it
        String kingsDay = "2026-04-27T00:00:00Z";
        assertEquals(List.of(), planted(List.of(allDay("Koningsdag", kingsDay), allDay("Koningsdag", kingsDay),
                allDay("Koningsdag", kingsDay))).only("G-SIGNATURE"));
    }

    @Test
    void aHolidayNameOnAnOrdinaryDayIsReported() {
        String nextDay = "2026-04-28T00:00:00Z";
        List<Violation> found = planted(List.of(allDay("Koningsdag", nextDay), allDay("Koningsdag", nextDay),
                allDay("Koningsdag", nextDay))).only("G-SIGNATURE");
        assertTrue(found.stream().anyMatch(v -> v.detail().startsWith("titles 'Koningsdag' in 3 of 3 plans")), "found " + found);
    }

    @Test
    void aValueInFewerPlansThanTheMinimumIsNoSignature() {
        List<Violation> found = planted(List.of(titled("Same title"), titled("Same title"), titled("Other"), titled("Another"),
                titled("A third"), titled("A fourth"))).only("G-SIGNATURE");
        assertEquals(List.of(), found, "two plans of six are 33 percent, but a chance repeat");
    }

    private static org.oblivios.decoy.content.plan.ContentPlan mailed(String from) {
        return RuleFixtures.with(RuleFixtures.bare(), new org.oblivios.decoy.content.surface.MailPlan(List.of(
                new org.oblivios.decoy.content.surface.MailMessage(from, "Same subject", "Same body",
                        java.time.Instant.parse("2026-11-20T10:00:00Z"), org.oblivios.decoy.content.surface.MailMessage.MailFolder.INBOX,
                        true, List.of(), org.oblivios.decoy.content.origin.Origin.world("self"))), java.util.Optional.empty()));
    }

    /** A real company sends every customer the same mail (owner, 2026-12-03). */
    @Test
    void theMailOfASenderOfTheCountryIsNoSignature() {
        String shop = Checks.packOf(RuleFixtures.bare().persona())
                .senders(org.oblivios.decoy.content.country.SenderKind.SHOP).get(0).name();
        assertEquals(List.of(), planted(List.of(mailed(shop), mailed(shop), mailed(shop))).only("G-SIGNATURE"));
    }

    @Test
    void theSameMailFromNoSenderIsReported() {
        List<Violation> found = planted(List.of(mailed("Nobody"), mailed("Nobody"), mailed("Nobody"))).only("G-SIGNATURE");
        assertEquals(2, found.size(), "the subject and the body: " + found);
    }

    @Test
    void platformStringsAreAllowed() {
        assertEquals(List.of(), notified("String A", "String A"), "every real phone with the app shows it");
    }

    @Test
    void aTitleThePlatformDoesNotWordIsReported() {
        assertEquals(1, notified("Written by hand", "String A").size());
    }

    @Test
    void noBirthdayAfterThe28thIsReported() {
        assertEquals(1, planted(List.of(birthdays(1000))).only("G-SPREAD").size());
        assertEquals(0, planted(List.of(birthdays(999))).only("G-SPREAD").size(), "too few birthdays to judge");
    }

    @Test
    void equalSharesOverAllContactsAreReported() {
        assertTrue(!planted(RuleFixtures.equalShares(12)).only("N-SHARE").isEmpty());
        assertEquals(List.of(), planted(RuleFixtures.equalShares(4)).only("N-SHARE"), "too few personas to judge");
    }

    @Test
    void theSameRhythmInEveryPersonaIsReported() {
        assertEquals(1, planted(RuleFixtures.rhythms(6, false)).only("N-RHYTHM").size());
        assertEquals(List.of(), planted(RuleFixtures.rhythms(6, true)).only("N-RHYTHM"), "each keeps its own hours");
    }

    @Test
    void instantsWithoutBurstsAreReported() {
        assertEquals(1, planted(List.of(RuleFixtures.evenCalls(300))).only("N-BURST").size());
        assertEquals(List.of(), planted(List.of(RuleFixtures.burstCalls(300))).only("N-BURST"));
    }

    @Test
    void everyCallOfOneLengthIsReported() {
        assertTrue(!planted(RuleFixtures.minuteCalls(5)).only("N-CALLSHAPE").isEmpty());
    }
}
